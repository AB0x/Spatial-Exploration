package com.ab0x.spatial.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ab0x.spatial.core.*
import com.ab0x.spatial.device.Captures
import kotlinx.coroutines.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

/** Parallel projection, so true isometric views and scale hold everywhere on screen. */
class ViewState { var yaw by mutableFloatStateOf(.7854f); var pitch by mutableFloatStateOf(.6155f); var zoom by mutableFloatStateOf(1f); var pan by mutableStateOf(Offset.Zero)
    fun set(y: Float, p: Float) { yaw = y; pitch = p; pan = Offset.Zero; zoom = 1f } }

private class Proj(s: Scene, v: ViewState, w: Float, h: Float) {
    val b = s.bounds(); val c = (b.first + b.second) * .5f; val r = max((b.second - b.first).len / 2, .05f)
    val k = min(w, h) * .43f / r * v.zoom; val ox = w / 2 + v.pan.x; val oy = h / 2 + v.pan.y
    val cy = cos(v.yaw); val sy = sin(v.yaw); val cp = cos(v.pitch); val sp = sin(v.pitch)
    fun x(p: V3) = ox + ((p.x - c.x) * cy - (p.z - c.z) * sy) * k
    private fun d(p: V3) = (p.x - c.x) * sy + (p.z - c.z) * cy
    fun y(p: V3) = oy - ((p.y - c.y) * cp - d(p) * sp) * k
    fun depth(p: V3) = d(p) * cp + (p.y - c.y) * sp
}

private fun paint(cv: android.graphics.Canvas, s: Scene, v: ViewState, w: Float, h: Float, dark: Boolean, dp: Float, pick: List<V3>) {
    val p = Proj(s, v, w, h); val a = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { strokeCap = android.graphics.Paint.Cap.ROUND; strokeJoin = android.graphics.Paint.Join.ROUND; style = android.graphics.Paint.Style.STROKE }
    val lo = p.b.first; val hi = p.b.second; val size = max(hi.x - lo.x, hi.z - lo.z).coerceAtLeast(.1f)
    val g = generateSequence(.05f) { it * if (it.toString().contains('5')) 2f else 5f }.first { size / it < 14 }
    a.color = if (dark) 0xFF343A40.toInt() else 0xFFC3C6C4.toInt(); a.strokeWidth = dp * .9f
    val x0 = floor(lo.x / g) * g - g; val x1 = ceil(hi.x / g) * g + g; val z0 = floor(lo.z / g) * g - g; val z1 = ceil(hi.z / g) * g + g
    fun ln(m: V3, n: V3) = cv.drawLine(p.x(m), p.y(m), p.x(n), p.y(n), a)
    var q = x0; while (q <= x1 + g / 2) { ln(V3(q, lo.y, z0), V3(q, lo.y, z1)); q += g }; q = z0; while (q <= z1 + g / 2) { ln(V3(x0, lo.y, q), V3(x1, lo.y, q)); q += g }
    if (s.cloudSize > 0) {
        val step = max(1, s.cloudSize / 60000); val bins = Array(4) { FloatArray(2 * (s.cloudSize / step + 1)) }; val n = IntArray(4); val hh = max(hi.y - lo.y, .01f)
        for (i in 0 until s.cloudSize step step) { val m = V3(s.cloud[3 * i], s.cloud[3 * i + 1], s.cloud[3 * i + 2]); val z = ((m.y - lo.y) / hh * 3.99f).toInt().coerceIn(0, 3); bins[z][n[z]++] = p.x(m); bins[z][n[z]++] = p.y(m) }
        val ramp = if (dark) intArrayOf(0xFF3E7FB8.toInt(), 0xFF58B7C9.toInt(), 0xFFA9CF7A.toInt(), 0xFFF7CB15.toInt()) else intArrayOf(0xFF0A4F92.toInt(), 0xFF12808F.toInt(), 0xFF4B8A2C.toInt(), 0xFF9C7600.toInt())
        a.strokeWidth = (dp * 1.7f * sqrt(v.zoom)).coerceIn(dp * 1.3f, dp * 5); for (z in 0..3) { a.color = ramp[z]; cv.drawPoints(bins[z], 0, n[z], a) }
    }
    for (k in s.strokes) { val l = k.loop; if (l.size < 2) continue; val path = android.graphics.Path(); l.forEachIndexed { i, m -> if (i == 0) path.moveTo(p.x(m), p.y(m)) else path.lineTo(p.x(m), p.y(m)) }; a.color = k.color or 0xFF000000.toInt(); a.strokeWidth = max(k.width * p.k, dp * 2); cv.drawPath(path, a)
        a.color = 0x33FFFFFF; a.strokeWidth = max(k.width * p.k, dp * 2) * .28f; cv.drawPath(path, a) }
    if (s.marks.isNotEmpty()) { a.color = if (dark) 0xFFF1EFE8.toInt() else 0xFF1B1E21.toInt(); a.strokeWidth = dp * 1.8f; val l = if (s.marks.size > 2) s.marks + s.marks[0] else s.marks; l.zipWithNext { m, n -> ln(m, n) }; a.color = if (dark) 0xFFFF5C93.toInt() else 0xFFC01A57.toInt(); a.strokeWidth = dp * 10; s.marks.forEach { cv.drawPoint(p.x(it), p.y(it), a) } }
    if (pick.isNotEmpty()) { a.color = 0xFFF7CB15.toInt(); a.strokeWidth = dp * 2.4f; if (pick.size == 2) ln(pick[0], pick[1]); pick.forEach { cv.drawCircle(p.x(it), p.y(it), dp * 8, a) } }
}

@Composable
fun SceneView(s: Scene, v: ViewState, m: Modifier, dark: Boolean = ink.dark, pick: List<V3> = emptyList(), still: Boolean = false, onTap: ((V3) -> Unit)? = null) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val touch = if (still) Modifier else Modifier.pointerInput(v) { awaitEachGesture { awaitFirstDown(false); do { val e = awaitPointerEvent(); val n = e.changes.count { it.pressed }
        if (n == 1) { val d = e.calculatePan(); v.yaw += d.x * .007f; v.pitch = (v.pitch + d.y * .007f).coerceIn(-1.5708f, 1.5708f) } else if (n > 1) { v.zoom = (v.zoom * e.calculateZoom()).coerceIn(.2f, 60f); v.pan += e.calculatePan() }
        e.changes.forEach { if (it.positionChanged()) it.consume() } } while (e.changes.any { it.pressed }) } }
    val tap = if (onTap == null) Modifier else Modifier.pointerInput(s) { detectTapGestures { o -> val p = Proj(s, v, size.width.toFloat(), size.height.toFloat()); var best: V3? = null; var bd = 44.dp.toPx(); var bz = -1e9f
        fun see(q: V3) { val d = hypot(p.x(q) - o.x, p.y(q) - o.y); val z = p.depth(q); if (d < bd * .75f || (d < bd * 1.2f && d < 44.dp.toPx() && z > bz + .02f && d < 14.dp.toPx())) { bd = max(d, 4f); best = q; bz = z } }
        s.marks.forEach(::see); s.strokes.forEach { it.pts.forEach(::see) }; for (i in 0 until s.cloudSize) see(V3(s.cloud[3 * i], s.cloud[3 * i + 1], s.cloud[3 * i + 2])); best?.let(onTap) } }
    Canvas(m.onSizeChanged { size = it }.then(touch).then(tap)) { val key = v.yaw + v.pitch + v.zoom + v.pan.x + v.pan.y; if (!key.isNaN()) drawIntoCanvas { paint(it.nativeCanvas, s, v, this.size.width, this.size.height, dark, density, pick) } }
}

@Composable
fun CapturesScreen(demoOpen: Boolean, back: () -> Unit) {
    val c = LocalContext.current; val paint = Paint.GREEN; var files by remember { mutableStateOf(Captures.list(c)) }; var open by remember { mutableStateOf<Pair<File?, Scene>?>(if (demoOpen) null to Samples.room() else null) }
    open?.let { (f, s) -> Viewer(f, s) { files = Captures.list(c); open = null }; return }
    ToolFrame("My captures", paint, back, scroll = false) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (files.isEmpty()) item { Txt("Nothing saved yet. Point maps and air drawings land here. Open an example to try the viewer and the export formats.", T.body, m = Modifier.padding(bottom = 8.dp)) }
            items(files, { it.name }) { f ->
                val s by produceState<Scene?>(null, f.lastModified()) { value = withContext(Dispatchers.IO) { runCatching { Captures.load(f) }.getOrNull() } }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(ink.slab).clickable { s?.let { open = f to it } }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(92.dp).clip(RoundedCornerShape(5.dp)).background(ink.ground)) { s?.let { SceneView(it, remember { ViewState() }, Modifier.fillMaxSize(), still = true) } }
                    Column(Modifier.padding(start = 14.dp)) { Txt(f.nameWithoutExtension, T.strong, lines = 2); Txt(s?.let(::about) ?: "", T.small, ink.dim); Txt(SimpleDateFormat("d MMM yyyy", Locale.US).format(Date(f.lastModified())), T.tick, ink.dim) }
                }
            }
            item { Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn("Example drawing", m = Modifier.weight(1f)) { open = null to Samples.knot() }; Btn("Example room", m = Modifier.weight(1f)) { open = null to Samples.room() } } }
        }
    }
}

private fun about(s: Scene) = listOfNotNull(s.strokes.size.takeIf { it > 0 }?.let { "$it stroke${if (it > 1) "s" else ""}" }, s.marks.size.takeIf { it > 0 }?.let { "$it points" }, s.cloudSize.takeIf { it > 0 }?.let { "%,d dots".format(Locale.US, it) }).joinToString(", ")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Viewer(file: File?, first: Scene, back: () -> Unit) {
    val c = LocalContext.current; val scope = rememberCoroutineScope(); val paint = Paint.GREEN; val v = remember { ViewState() }
    var f by remember { mutableStateOf(file) }; var s by remember { mutableStateOf(first) }; val past = remember { mutableStateListOf<Scene>() }; var pick by remember { mutableStateOf(emptyList<V3>()) }
    var export by remember { mutableStateOf(false) }; var ask by remember { mutableStateOf("") }; var busy by remember { mutableStateOf("") }; var dirty by remember { mutableStateOf(file == null) }
    fun edit(what: String, g: (Scene) -> Scene) { if (busy.isNotEmpty()) return; busy = what; val was = s; scope.launch { val n = withContext(Dispatchers.Default) { g(was) }; if (n.isEmpty) busy = "" else { past += was; s = n; pick = emptyList(); dirty = true; busy = "" } } }
    fun save() { val k = f; if (k == null) f = Captures.save(c, "Example", s) else k.writeText(s.write()); dirty = false }
    BackHandler { if (dirty && past.isNotEmpty()) ask = "leave" else back() }
    val (a, b) = remember(s) { s.bounds() }
    Column(Modifier.fillMaxSize().background(ink.ground).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().height(60.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) { BackArrow({ if (dirty && past.isNotEmpty()) ask = "leave" else back() }); Txt(f?.nameWithoutExtension ?: "Example", T.title.copy(fontSize = T.head.fontSize), m = Modifier.weight(1f).clickable(f != null) { ask = "name" }, lines = 1); Btn("Export", paint) { export = true } }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            SceneView(s, v, Modifier.fillMaxSize(), pick = pick) { pick = if (pick.size == 1) pick + it else listOf(it) }
            Column(Modifier.align(Alignment.TopStart).padding(start = 20.dp, top = 4.dp)) { Txt("${(b.x - a.x).f(2)} × ${(b.z - a.z).f(2)} × ${(b.y - a.y).f(2)} m", T.mid); Txt("Wide, deep, high. ${about(s)}", T.small, ink.dim) }
            if (busy.isNotEmpty()) Txt(busy, T.strong, m = Modifier.align(Alignment.Center).clip(RoundedCornerShape(6.dp)).background(ink.raised).padding(14.dp))
            if (pick.isNotEmpty()) Column(Modifier.align(Alignment.BottomStart).padding(20.dp).clip(RoundedCornerShape(6.dp)).background(ink.raised).padding(horizontal = 14.dp, vertical = 8.dp)) { if (pick.size == 1) Txt("Touch a second point", T.strong) else { val d = pick[1] - pick[0]; Reading(d.len.f(3), "m", T.mid); Txt("Across ${hypot(d.x, d.z).f(3)}, up ${d.y.f(3)}", T.small, ink.dim) } }
        }
        Pad(Modifier.padding(bottom = 14.dp), top = 8.dp) {
            Pick(listOf(0 to "Isometric", 1 to "Top", 2 to "Front", 3 to "Side"), when { abs(v.pitch - .6155f) < .01f && abs(v.yaw - .7854f) < .01f -> 0; abs(v.pitch - 1.5708f) < .01f && abs(v.yaw) < .01f -> 1; abs(v.pitch) < .01f && abs(v.yaw) < .01f -> 2; abs(v.pitch) < .01f && abs(v.yaw - 1.5708f) < .01f -> 3; else -> -1 }, paint) { when (it) { 0 -> v.set(.7854f, .6155f); 1 -> v.set(0f, 1.5708f); 2 -> v.set(0f, 0f); else -> v.set(1.5708f, 0f) } }
            Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("Undo", on = past.isNotEmpty()) { s = past.removeAt(past.lastIndex); pick = emptyList() }
                if (s.strokes.isNotEmpty()) {
                    Btn("Smooth") { edit("Smoothing") { x -> Scene(x.strokes.map { it.with(Shape.smooth(it.pts, it.closed)) }, x.marks, x.cloud) } }
                    Btn("Flatten") { edit("Flattening") { x -> val pl = Shape.fitPlane(x.strokes.flatMap { it.pts }); Scene(x.strokes.map { k -> k.with(k.pts.map(pl::project)) }, x.marks, x.cloud) } }
                    Btn("Close shape") { edit("Closing") { x -> Scene(x.strokes.map { k -> if (k.pts.size > 8 && (k.pts.last() - k.pts[0]).len < k.length * .25f) k.with(k.pts, true) else k }, x.marks, x.cloud) } }
                    Btn("Fewer points") { edit("Simplifying") { x -> Scene(x.strokes.map { it.with(Shape.simplify(it.pts, .004f)) }, x.marks, x.cloud) } }
                    if (s.strokes.size > 1) Btn("Drop last stroke") { edit("Removing") { x -> Scene(x.strokes.dropLast(1), x.marks, x.cloud) } }
                }
                if (s.cloudSize > 0) { Btn("Remove specks") { edit("Cleaning") { x -> Scene(x.strokes, x.marks, Shape.denoise(x.cloud)) } }
                    Btn("Trim edges") { edit("Trimming") { x -> val (l, h) = x.bounds(); val m = (h - l) * .04f; val o = ArrayList<Float>(); for (i in 0 until x.cloudSize) { val (p, q, r) = Triple(x.cloud[3 * i], x.cloud[3 * i + 1], x.cloud[3 * i + 2]); if (p > l.x + m.x && p < h.x - m.x && q > l.y + m.y && q < h.y - m.y && r > l.z + m.z && r < h.z - m.z) { o += p; o += q; o += r } }; Scene(x.strokes, x.marks, o.toFloatArray()) } } }
                Btn("Resize") { ask = "size" }; if (f != null) Btn("Delete") { ask = "delete" }
            }
            Btn(if (dirty) "Save" else "Saved", if (dirty) paint else null, Modifier.fillMaxWidth().padding(top = 10.dp), dirty) { save() }
        }
    }
    when (ask) {
        "name" -> Ask("Rename", f!!.nameWithoutExtension, onClose = { ask = "" }) { f = Captures.rename(c, f!!, it); ask = "" }
        "size" -> { val big = max(b.x - a.x, max(b.y - a.y, b.z - a.z)); Ask("Longest side", big.toDouble().f(3), "m", true, { ask = "" }) { t -> val k = (t.replace(',', '.').toFloatOrNull() ?: 0f) / big; ask = ""; if (k > 0 && k < 1000) edit("Resizing") { x -> val y = x.map { it * k }; Scene(y.strokes.map { Stroke(it.color, it.width * k, it.pts, it.closed) }, y.marks, y.cloud) } } }
        "delete" -> Sure("Delete this capture?", "It cannot be brought back.", "Delete", { ask = "" }) { f?.delete(); back() }
        "leave" -> Sure("Leave without saving?", "Your edits will be lost.", "Leave", { ask = "" }) { back() }
    }
    if (export) ModalBottomSheet({ export = false }, containerColor = ink.slab, sheetState = rememberModalBottomSheetState(true)) { Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
        var note by remember { mutableStateOf("") }; val name = (f?.nameWithoutExtension ?: "Example").replace(' ', '_')
        Txt("Export", T.title); Txt(note.ifEmpty { "Solids are built from strokes and dots. A big sweep can take a few seconds." }, T.small, ink.dim, Modifier.padding(top = 2.dp, bottom = 8.dp))
        fun run(ext: String, mime: String, share: Boolean, make: () -> ByteArray) { note = "Working"; scope.launch { val r = withContext(Dispatchers.Default) { runCatching(make) }; r.onSuccess { d -> note = if (share) { Captures.share(c, "$name.$ext", mime, d); "" } else if (withContext(Dispatchers.IO) { Captures.download(c, "$name.$ext", mime, d) }) "Saved to Downloads, Spatial Exploration" else "Could not save" }.onFailure { note = "That export failed. Try removing specks first." } } }
        val png = { val m = Bitmap.createBitmap(1600, 1600, Bitmap.Config.ARGB_8888); m.eraseColor(0xFFF8F8F6.toInt()); paint(android.graphics.Canvas(m), s, v, 1600f, 1600f, false, 3f, emptyList()); ByteArrayOutputStream().also { m.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray() }
        (Format.entries.map { x -> Triple(x.title to x.note, x.ext to x.mime) { Export.bytes(s, x) } } + Triple("PNG" to "Picture of the current view", "png" to "image/png", png)).forEach { (t, e, make) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Txt(t.first, T.strong); Txt(t.second, T.small, ink.dim) }; TextButton({ run(e.first, e.second, false, make) }) { Txt("Download", T.strong, paint.color) }; TextButton({ run(e.first, e.second, true, make) }) { Txt("Share", T.strong, paint.color) } }
        }
    } }
}

@Composable private fun Sure(t: String, m: String, yes: String, no: () -> Unit, go: () -> Unit) = AlertDialog(no, containerColor = ink.raised, shape = RoundedCornerShape(10.dp), title = { Txt(t, T.head) }, text = { Txt(m, T.body) }, confirmButton = { TextButton(go) { Txt(yes, T.strong) } }, dismissButton = { TextButton(no) { Txt("Cancel", T.body, ink.dim) } })
