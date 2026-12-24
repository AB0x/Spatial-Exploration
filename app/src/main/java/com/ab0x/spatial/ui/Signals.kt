package com.ab0x.spatial.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.ab0x.spatial.core.*
import com.ab0x.spatial.device.*
import kotlin.math.*

/** Asks for what a tool needs, says why, and gets out of the way once granted. */
@Composable
fun Gate(perms: List<String>, why: String, paint: Paint, must: List<String> = perms, body: @Composable () -> Unit) {
    val c = LocalContext.current; val prefs = remember { Prefs(c) }; val key = "asked ${perms.joinToString().hashCode()}"
    fun has(l: List<String>) = l.all { c.granted(it) || it == android.Manifest.permission.ACCESS_COARSE_LOCATION }
    // Parts that are only nice to have are asked for once, then left alone.
    var ok by remember { mutableStateOf(has(perms) || (has(must) && prefs.num(key, 0.0) > 0)) }; var no by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { prefs.put(key, 1.0); ok = has(must); no = !ok }
    if (ok || Demo.on) body() else Pad(top = 28.dp) {
        Txt(why, T.body); Btn("Allow and start", paint, Modifier.fillMaxWidth().padding(top = 18.dp)) { ask.launch(perms.toTypedArray()) }
        if (no) { Txt("Something this tool cannot do without was not allowed. For location, choose Precise. If Android no longer asks, turn it on in settings.", T.small, ink.dim, Modifier.padding(top = 12.dp)); Btn("Open settings", m = Modifier.fillMaxWidth().padding(top = 10.dp)) { c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", c.packageName, null))) } }
    }
}

/** Runs something only while the screen is really in front of the person: it stops the moment the app is left and resumes on return.
 *  Pause is used rather than stop, which Android may deliver seconds late. */
@Composable
fun WhileShown(vararg keys: Any?, start: () -> Unit, stop: () -> Unit) {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner, *keys) {
        var up = false
        val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME && !up) { up = true; start() } else if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE && up) { up = false; stop() } }
        owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o); if (up) stop() }
    }
}

/** Sideways-scrolling choices, for when there are too many to share one row. */
@Composable
fun Chips(items: List<String>, sel: Int, paint: Paint, m: Modifier = Modifier, on: (Int) -> Unit) = Row(m.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    items.forEachIndexed { i, s -> Box(Modifier.heightIn(min = 44.dp).clip(RoundedCornerShape(6.dp)).background(if (i == sel) ink.raised else ink.slab).selectable(i == sel, role = Role.RadioButton) { on(i) }.padding(horizontal = 14.dp), Alignment.Center) { Txt(s, T.small.copy(fontWeight = if (i == sel) T.strong.fontWeight else T.body.fontWeight), if (i == sel) paint.color else ink.dim) } }
}

/** Scrolling picture of a spectrum over time, newest at the top. */
class Fall(val w: Int, val h: Int) {
    val bmp: Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(ramp[0]) }; var top = 0; private set; var ticks by mutableIntStateOf(0); private set; private val line = IntArray(w)
    fun add(v: FloatArray, lo: Float, hi: Float) {
        if (v.isEmpty()) return
        for (x in 0 until w) { val a = x * v.size / w; val b = max(a + 1, (x + 1) * v.size / w); var m = -999f; for (k in a until min(b, v.size)) if (v[k] > m) m = v[k]; line[x] = ramp[((m - lo) / (hi - lo) * 255).toInt().coerceIn(0, 255)] }
        top = (top - 1 + h) % h; bmp.setPixels(line, 0, w, 0, top, w, 1); ticks++
    }
    companion object { val ramp = IntArray(256) { i -> val stops = listOf(0f to 0xFF15181B, .3f to 0xFF35276B, .55f to 0xFFB02E7E, .75f to 0xFFFF8A33, .9f to 0xFFF7CB15, 1f to 0xFFFFFFFF); val t = i / 255f; val k = stops.indexOfLast { it.first <= t }.coerceAtMost(stops.size - 2); val (a, ca) = stops[k]; val (b, cb) = stops[k + 1]; val u = (t - a) / (b - a); fun ch(s: Int) = (((ca shr s) and 255) + (((cb shr s) and 255) - ((ca shr s) and 255)) * u).toInt()
    (255 shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0) } }
}

@Composable
fun FallView(f: Fall, m: Modifier, over: DrawScope.() -> Unit = {}) = Canvas(m.clip(RoundedCornerShape(6.dp)).background(Color(0xFF15181B))) {
    if (f.ticks >= 0) { val img = f.bmp.asImageBitmap(); val a = f.h - f.top; val cut = (size.height * a / f.h).roundToInt(); val w = size.width.roundToInt()
        drawImage(img, IntOffset(0, f.top), IntSize(f.w, a), IntOffset(0, 0), IntSize(w, cut)); if (f.top > 0) drawImage(img, IntOffset(0, 0), IntSize(f.w, f.top), IntOffset(0, cut), IntSize(w, size.height.roundToInt() - cut)) }
    over()
}

val Kind.paint get() = when (this) { Kind.WIFI -> Paint.BLUE; Kind.BLUETOOTH -> Paint.PINK; Kind.CELL -> Paint.ORANGE; Kind.SATELLITE -> Paint.YELLOW }
private fun mhz(f: Double) = if (f >= 1000) "${(f / 1000).f(3)} GHz" else "${f.f(1)} MHz"

@Composable
fun SpectrumScreen(start: Int, back: () -> Unit, firstBand: Int = 0) {
    val c = LocalContext.current; val paint = Paint.PURPLE; var tab by remember { mutableIntStateOf(start) }; var band by remember { mutableIntStateOf(firstBand) }
    ToolFrame("Spectrum", paint, back, listOf("Measure", "Live data", "How it works"), tab, { tab = it }) {
        if (tab == 2) { Lesson(Signals.spectrum, paint); return@ToolFrame }
        Gate(Perms.place + Perms.wifi + Perms.blue + Perms.mic, "To list every transmitter, Android wants location, nearby devices and the microphone. The app only listens. Names and sounds stay on this phone.", paint, Perms.place) {
            val ear = remember { RadioEar(c) }; WhileShown(Demo.on, start = { if (!Demo.on) ear.start() }, stop = { ear.stop() })
            val t by rememberTick(400); val made = if (Demo.on) RadioEar.demo(t * .4) else emptyList(); fun of(k: Kind) = if (Demo.on) made.filter { it.kind == k }.sortedByDescending { it.dbm } else if (t >= 0) ear.list(k) else emptyList()
            val sound = rememberSound(band == 0 || band == 6 || tab == 1)
            if (tab == 0) {
                Chips(listOf("Everything", "2.4 GHz", "5 GHz", "6 GHz", "Cellular", "Satellites", "Sound"), band, paint, Modifier.padding(top = 14.dp)) { band = it }
                Pad(top = 14.dp) {
                    val wifi = of(Kind.WIFI)
                    when (band) {
                        0 -> { Dial2(Kind.entries.flatMap(::of), sound, Modifier.fillMaxWidth().height(330.dp)); Legend() }
                        1 -> Humps(wifi.filter { it.mhz < 3000 }, of(Kind.BLUETOOTH), 2400.0, 2485.0, listOf(1, 6, 11, 14).map { (if (it == 14) 2484.0 else 2407.0 + 5 * it) to "$it" })
                        2 -> Humps(wifi.filter { it.mhz in 5000.0..5925.0 }, emptyList(), 5150.0, 5895.0, listOf(36, 64, 100, 140, 165).map { 5000.0 + 5 * it to "$it" })
                        3 -> Humps(wifi.filter { it.mhz in 5925.0..7200.0 }, emptyList(), 5925.0, 7125.0, listOf(1, 53, 117, 181, 233).map { 5950.0 + 5 * it to "$it" })
                        4 -> Cells(of(Kind.CELL), Modifier.fillMaxWidth().height(260.dp))
                        5 -> Sky(of(Kind.SATELLITE), Modifier.fillMaxWidth().height(330.dp))
                        else -> SoundView(sound)
                    }
                    val list = when (band) { 0 -> Kind.entries.flatMap { of(it).take(if (it == Kind.WIFI) 4 else 3) }; 1 -> wifi.filter { it.mhz < 3000 } + of(Kind.BLUETOOTH); 2 -> wifi.filter { it.mhz in 5000.0..5925.0 }; 3 -> wifi.filter { it.mhz in 5925.0..7200.0 }; 4 -> of(Kind.CELL); 5 -> of(Kind.SATELLITE); else -> emptyList() }
                    val why = if (Demo.on) emptyList() else (when (band) { 0 -> Kind.entries.toList(); 1, 2, 3 -> listOf(Kind.WIFI); 4 -> listOf(Kind.CELL); 5 -> listOf(Kind.SATELLITE); else -> emptyList() }).mapNotNull { k -> ear.notes[k]?.let { "${k.title}: $it" } }
                    why.forEach { Txt(it, T.small, m = Modifier.padding(top = 10.dp)) }
                    if (band != 6) { Head(if (band == 0) "Strongest" else if (list.isEmpty()) "Nothing heard here yet" else "${list.size} heard"); if (list.isEmpty() && band in 1..3) Txt("Android allows a fresh Wi-Fi scan about every half minute, so give it a moment.", T.small, ink.dim); list.take(60).forEach { Heard(it) } }
                }
            } else Pad {
                Params(Kind.entries.flatMap { k -> val l = of(k); listOf(Param("${k.title}, transmitters", "${l.size}", if (Demo.on) null else ear.notes[k]), Param("${k.title}, strongest", l.firstOrNull()?.let { "${it.dbm.f(0)} dBm at ${mhz(it.mhz)}" } ?: "–", l.firstOrNull()?.name)) } + listOf(
                    Param("Wi-Fi scans", if (Demo.on) "–" else "${ear.scans}", if (ear.throttled) "Android limits apps to 4 every 2 minutes. Developer options can lift it" else "limit lifted, scanning every 4 s"), Param("Bluetooth packets", if (Demo.on) "–" else "${ear.packets[Kind.BLUETOOTH] ?: 0}"),
                    Param("Routers that measure distance", "${of(Kind.WIFI).count { "measure distance" in it.detail }}"), Param("Loudest sound", sound.value?.let { s -> val i = s.indices.drop(3).maxByOrNull { s[it] } ?: 0; "${(i * 48000.0 / 4096).f(0)} Hz at ${s[i].f(0)} dB" } ?: "–", "0 dB is the loudest the microphone can record")))
                Head("Every transmitter"); Kind.entries.flatMap(::of).take(150).forEach { Heard(it) }
            }
        }
    }
}

@Composable
private fun Heard(e: Emitter) = Row(Modifier.fillMaxWidth().padding(vertical = 7.dp).height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
    PaintMark(e.kind.paint.color, Modifier.padding(vertical = 3.dp).width(5.dp).fillMaxHeight())
    Column(Modifier.weight(1f).padding(start = 13.dp, end = 10.dp)) { Txt(e.name, T.strong, lines = 1); Txt(mhz(e.mhz) + ". " + e.detail, T.tick, ink.dim) }
    Column(horizontalAlignment = Alignment.End) { Txt("${e.dbm.f(0)} dBm", T.data); if (!e.metres.isNaN()) Txt("${e.metres.f(1)} ± ${max(.5, e.metresSd).f(1)} m", T.tick, Paint.PURPLE.color) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun Legend() = FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { (Kind.entries.map { it.title to it.paint } + ("Sound" to Paint.GREEN)).forEach { (n, p) -> Row(verticalAlignment = Alignment.CenterVertically) { PaintMark(p.color, Modifier.size(14.dp, 5.dp)); Txt(n, T.tick, m = Modifier.padding(start = 7.dp)) } } }

@Composable
private fun rememberSound(on: Boolean): State<FloatArray?> {
    val c = LocalContext.current; val out = remember { mutableStateOf<FloatArray?>(null) }
    val state = remember { arrayOf<Any?>(null, false) } // microphone, stop flag for the invented feed
    WhileShown(on, Demo.on, start = {
        if (on) { val sp = RealSpectrum(4096, 48000); val smooth = FloatArray(2048) { -120f }; val dead = BooleanArray(1); state[1] = dead
            fun put(s: FloatArray) { for (i in s.indices) smooth[i] += (s[i] - smooth[i]) * if (s[i] > smooth[i]) .6f else .2f; out.value = smooth.copyOf() }
            if (Demo.on) Thread { val r = java.util.Random(2); var k = 0; while (!dead[0]) { k++; put(FloatArray(2048) { i -> val f = i * 11.72; (-92 + r.nextGaussian() * 3 - f / 1500 + 34 * exp(-((f - 420) / 260).pow(2)) + 22 * exp(-((f - 1900) / 500).pow(2)) * (1 + .4 * sin(k / 6.0)) + (if (abs(f - 19000) < 40) 38 else 0)).toFloat() }); Thread.sleep(90) } }.start()
            else if (c.granted(android.Manifest.permission.RECORD_AUDIO)) state[0] = Mic(c, 4096, false) { x, _ -> put(sp.run(x)) }.also { it.start() } }
    }, stop = { (state[1] as? BooleanArray)?.set(0, true); (state[0] as? Mic)?.stop(); state[0] = null })
    return out
}

private fun DrawScope.label(tm: TextMeasurer, s: String, x: Float, y: Float, c: Color, mid: Boolean = true) { val g = tm.measure(s, T.tick.copy(color = c)); drawText(g, topLeft = Offset((if (mid) x - g.size.width / 2 else x).coerceIn(0f, max(0f, size.width - g.size.width)), y)) }

/** The whole dial: sound below, radio above, each on its own logarithmic scale. */
@Composable
private fun Dial2(all: List<Emitter>, sound: State<FloatArray?>, m: Modifier) {
    val k = ink; val tm = rememberTextMeasurer(); val cols = Kind.entries.associateWith { it.paint.color }; val green = Paint.GREEN.color
    Canvas(m.clip(RoundedCornerShape(6.dp)).background(k.slab)) {
        val pad = 12.dp.toPx(); val w = size.width - 2 * pad; val h1 = size.height * .6f; val base = h1 - 24.dp.toPx(); val top = 34.dp.toPx()
        fun x(f: Double) = pad + w * (ln(f / 600) / ln(7200 / 600.0)).toFloat()
        label(tm, "Radio", pad, 9.dp.toPx(), k.text, false); for (f in listOf(700, 1000, 1500, 2400, 5000, 7000)) { drawLine(k.line.copy(alpha = .5f), Offset(x(f.toDouble()), top), Offset(x(f.toDouble()), base), 1f); label(tm, if (f < 1000) "$f MHz" else if (f == 1000) "1 GHz" else (f / 1000.0).f(if (f % 1000 == 0) 0 else 1), x(f.toDouble()), base + 5.dp.toPx(), k.dim) }
        drawLine(k.line, Offset(pad, base), Offset(pad + w, base), 1.5.dp.toPx())
        for (e in all.sortedBy { it.dbm }) { val lo = if (e.kind == Kind.SATELLITE) -160.0 else if (e.kind == Kind.CELL) -130.0 else -100.0; val hi = if (e.kind == Kind.SATELLITE) -125.0 else if (e.kind == Kind.CELL) -70.0 else -35.0
            val y = base - (base - top) * (((e.dbm - lo) / (hi - lo)).coerceIn(.06, 1.0)).toFloat(); val wd = max(3.dp.toPx(), x(e.mhz + e.width / 2) - x(max(601.0, e.mhz - e.width / 2))); drawLine(cols[e.kind]!!.copy(alpha = .72f), Offset(x(e.mhz.coerceIn(610.0, 7190.0)), base), Offset(x(e.mhz.coerceIn(610.0, 7190.0)), y), wd, if (wd < 12.dp.toPx()) StrokeCap.Round else StrokeCap.Butt) }
        val b2 = size.height - 24.dp.toPx(); val t2 = h1 + 24.dp.toPx(); fun xs(f: Double) = pad + w * (ln(f / 40) / ln(24000 / 40.0)).toFloat()
        label(tm, "Sound", pad, h1 + 2.dp.toPx(), k.text, false); for (f in listOf(100, 1000, 5000, 20000)) { drawLine(k.line.copy(alpha = .5f), Offset(xs(f.toDouble()), t2), Offset(xs(f.toDouble()), b2), 1f); label(tm, if (f < 1000) "$f Hz" else "${f / 1000} kHz", xs(f.toDouble()), b2 + 5.dp.toPx(), k.dim) }
        sound.value?.let { s -> val p = Path(); p.moveTo(pad, b2); var i = 4; while (i < s.size) { val step = max(1, i / 28); var v = -200f; for (q in i until min(s.size, i + step)) v = max(v, s[q]); p.lineTo(xs(i * 48000.0 / 4096).coerceAtLeast(pad), b2 - (b2 - t2) * ((v + 110) / 90).coerceIn(0f, 1f)); i += step }; p.lineTo(pad + w, b2); p.close(); drawPath(p, green.copy(alpha = .75f)) }
        drawLine(k.line, Offset(pad, b2), Offset(pad + w, b2), 1.5.dp.toPx())
    }
}

@Composable
private fun Humps(wifi: List<Emitter>, blue: List<Emitter>, lo: Double, hi: Double, ticks: List<Pair<Double, String>>) {
    val k = ink; val tm = rememberTextMeasurer(); val cols = listOf(Paint.BLUE, Paint.GREEN, Paint.ORANGE, Paint.YELLOW, Paint.PURPLE, Paint.RED).map { it.color }; val pink = Paint.PINK.color
    Canvas(Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(6.dp)).background(k.slab)) {
        val l = 34.dp.toPx(); val w = size.width - l - 10.dp.toPx(); val top = 26.dp.toPx(); val base = size.height - 26.dp.toPx(); fun x(f: Double) = l + w * ((f - lo) / (hi - lo)).toFloat()
        fun y(d: Double) = base - (base - top) * ((d + 100) / 70).coerceIn(.02, 1.0).toFloat()
        for (d in listOf(-90, -70, -50, -30)) { drawLine(k.line.copy(alpha = .45f), Offset(l, y(d.toDouble())), Offset(l + w, y(d.toDouble())), 1f); label(tm, "$d".replace('-', '−'), 4.dp.toPx(), y(d.toDouble()) - 7.dp.toPx(), k.dim, false) }
        label(tm, "dBm", 4.dp.toPx(), 5.dp.toPx(), k.dim, false); label(tm, "Ch.", 4.dp.toPx(), base + 6.dp.toPx(), k.dim, false); for ((f, s) in ticks) { drawLine(k.line, Offset(x(f), base), Offset(x(f), base + 4.dp.toPx()), 1.5.dp.toPx()); label(tm, s, x(f), base + 6.dp.toPx(), k.dim) }
        blue.firstOrNull()?.let { b -> for (f in listOf(2402.0, 2426.0, 2480.0)) drawLine(pink.copy(alpha = .8f), Offset(x(f), base), Offset(x(f), y(b.dbm)), 4.dp.toPx(), StrokeCap.Round) }
        val taken = ArrayList<Rect>()
        for (e in wifi.sortedBy { it.dbm }) { val c = cols[abs(e.id.hashCode()) % cols.size]; val a = x(e.mhz - e.width / 2); val b = x(e.mhz + e.width / 2); val s = (b - a) * .12f; val t = y(e.dbm); val p = Path().apply { moveTo(a - s * .4f, base); lineTo(a + s, t); lineTo(b - s, t); lineTo(b + s * .4f, base); close() }; drawPath(p, c.copy(alpha = .13f)); drawPath(p, c, style = Stroke(2.dp.toPx(), join = StrokeJoin.Round)) }
        for (e in wifi.sortedByDescending { it.dbm }) { val c = cols[abs(e.id.hashCode()) % cols.size]; val g = tm.measure(e.name.take(18), T.tick.copy(color = c)); val r = Rect(Offset((x(e.mhz) - g.size.width / 2).coerceIn(l, size.width - g.size.width - 4), y(e.dbm) - g.size.height - 2.dp.toPx()), Size(g.size.width.toFloat(), g.size.height.toFloat())); if (taken.none { it.overlaps(r) }) { taken += r; drawText(g, topLeft = r.topLeft) } }
    }
    if (blue.isNotEmpty()) Txt("The three pink lines are Bluetooth's announcement channels, drawn at the strongest device.", T.small, ink.dim, Modifier.padding(top = 8.dp))
}

@Composable
private fun Cells(l: List<Emitter>, m: Modifier) { val k = ink; val o = Paint.ORANGE.color; val tm = rememberTextMeasurer(); Canvas(m.clip(RoundedCornerShape(6.dp)).background(k.slab)) {
    val pad = 14.dp.toPx(); val w = size.width - 2 * pad; val base = size.height - 26.dp.toPx(); val top = 40.dp.toPx(); fun x(f: Double) = pad + w * (ln(f / 600) / ln(4000 / 600.0)).toFloat()
    fun y(d: Double) = base - (base - top) * ((d + 135) / 70).coerceIn(.04, 1.0).toFloat()
    for (f in listOf(700, 900, 1500, 2000, 2600, 3500)) { drawLine(k.line.copy(alpha = .5f), Offset(x(f.toDouble()), top), Offset(x(f.toDouble()), base), 1f); label(tm, "$f", x(f.toDouble()), base + 6.dp.toPx(), k.dim) }; label(tm, "MHz", size.width, 6.dp.toPx(), k.dim); drawLine(k.line, Offset(pad, base), Offset(pad + w, base), 1.5.dp.toPx())
    val done = ArrayList<Float>(); for (e in l) { val a = x(e.mhz - e.width / 2); val b = max(a + 5.dp.toPx(), x(e.mhz + e.width / 2)); drawRect(o.copy(alpha = if (e.used) .95f else .4f), Offset(a, y(e.dbm)), Size(b - a, base - y(e.dbm))); if (done.none { abs(it - a) < 58.dp.toPx() }) { done += a; label(tm, e.name, (a + b) / 2, y(e.dbm) - 17.dp.toPx(), if (e.used) k.text else k.dim) } }
} }

@Composable
private fun Sky(l: List<Emitter>, m: Modifier) { val k = ink; val tm = rememberTextMeasurer(); val cols = mapOf("GPS" to Paint.YELLOW.color, "Galileo" to Paint.BLUE.color, "GLONASS" to Paint.RED.color, "BeiDou" to Paint.ORANGE.color, "QZSS" to Paint.GREEN.color); Canvas(m) {
    val o = center; val r = min(size.width, size.height) / 2 - 18.dp.toPx(); for (e in listOf(0, 30, 60)) drawCircle(k.line, r * (90 - e) / 90f, o, style = Stroke(1.3.dp.toPx())); listOf("N", "E", "S", "W").forEachIndexed { i, s -> val a = i * PI / 2 - PI / 2; val g = tm.measure(s, T.strong.copy(color = k.dim)); drawText(g, topLeft = o + Offset(cos(a).toFloat(), sin(a).toFloat()) * (r + 9.dp.toPx()) - Offset(g.size.width / 2f, g.size.height / 2f)) }
    for (e in l.distinctBy { it.name }) { val a = Math.toRadians(e.azimuth - 90.0); val p = o + Offset(cos(a).toFloat(), sin(a).toFloat()) * (r * (90 - e.elevation) / 90f); val c = cols[e.name.substringBefore(' ')] ?: k.dim; val s = (4 + (e.dbm + 154).coerceIn(0.0, 28.0) / 3).dp.toPx(); if (e.used) drawCircle(c, s, p) else drawCircle(c, s, p, style = Stroke(2.dp.toPx())); label(tm, e.name, p.x, p.y + s + 1.dp.toPx(), k.text) }
}; Txt("The sky above you, north at the top. Bigger means stronger; filled means used for your position.", T.small, ink.dim) }

@Composable
private fun SoundView(s: State<FloatArray?>) { val f = remember { Fall(240, 130) }; val v = s.value; LaunchedEffect(v) { v?.let { f.add(it, -105f, -30f) } }
    val i = v?.let { a -> a.indices.drop(3).maxByOrNull { a[it] } } ?: 0; Txt("Loudest pitch", T.small, ink.dim); Reading(if (v == null) "–" else (i * 48000.0 / 4096).f(0), "Hz", T.big)
    Graph(listOf(Line(v ?: FloatArray(0), Paint.GREEN.color)), "0 to 24 kHz", Modifier.fillMaxWidth().padding(top = 8.dp).height(180.dp), 60f, 0); Spacer(Modifier.height(8.dp)); FallView(f, Modifier.fillMaxWidth().height(180.dp)); Txt("Time runs downward. Bright means loud.", T.small, ink.dim, Modifier.padding(top = 6.dp)) }

@Composable
fun RadiosScreen(back: () -> Unit) { val c = LocalContext.current; val t by rememberTick(2500); val l = remember(t) { runCatching { RadioParts.list(c) }.getOrDefault(emptyList()) }
    ToolFrame("Radios in this phone", Paint.PURPLE, back) { Pad(top = 8.dp) {
        Txt("Everything in this phone that sends or receives a signal. Android lets apps use each one, but keeps the raw radio waves to itself, so the tools work from strength, timing and channel.", T.body)
        l.forEach { p -> Column(Modifier.padding(top = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Txt(p.name, T.head, m = Modifier.weight(1f)); Txt(p.state, T.strong, if (p.on) Paint.GREEN.color else ink.dim) }
            Txt(p.band, T.mid.copy(fontSize = T.body.fontSize * 1.15f), Paint.PURPLE.color, Modifier.padding(top = 1.dp)); Txt(p.can + ".", T.body, m = Modifier.padding(top = 3.dp)); Txt("Used in: ${p.here}", T.small, ink.dim, Modifier.padding(top = 2.dp)) } }
        Note("There is no FM radio chip an app can reach in this phone. For FM and everything between, plug an RTL-SDR receiver into the USB port and open Software radio.", Paint.PURPLE)
    } } }
