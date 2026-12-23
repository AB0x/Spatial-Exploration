package com.ab0x.spatial.ui

import android.Manifest
import android.hardware.Sensor
import android.hardware.SensorManager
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.ab0x.spatial.core.*
import com.ab0x.spatial.device.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.*

private const val DRILL = "Never use this to decide a spot is safe to drill. It cannot see copper, plastic pipe or wires without current. Use a proper detector and isolate the circuit."

@Composable
private fun rememberMagnet(): Triple<Stream, MagnetEngine, Long> {
    val c = LocalContext.current; val sm = Hub.manager(c)
    val s = remember { sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED) ?: sm.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) }
    val mag = rememberStream(s, Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED, SensorManager.SENSOR_DELAY_FASTEST); val rot = rememberStream(Sensor.TYPE_GAME_ROTATION_VECTOR)
    val e = remember(mag, rot) { MagnetEngine(mag, rot) }
    LaunchedEffect(e) { delay(900); while (!mag.live) delay(200); e.zero() }
    val t by rememberTick(33); if (t >= 0) e.update()
    return Triple(mag, e, t)
}

@Composable
fun MetalScreen(prefs: Prefs, start: Int, back: () -> Unit) {
    val paint = Paint.RED; var tab by remember { mutableIntStateOf(start) }
    val (mag, e, t) = rememberMagnet()
    var beep by remember { mutableStateOf(prefs.num("beep", 0.0) > 0) }; val beeper = remember { Beeper() }; DisposableEffect(Unit) { onDispose { beeper.close() } }
    var spacer by remember { mutableDoubleStateOf(prefs.num("spacer", 20.0)) }; var near by remember { mutableDoubleStateOf(Double.NaN) }; var far by remember { mutableDoubleStateOf(Double.NaN) }
    if (beep && t >= 0 && tab == 0) beeper.update(ln(1 + e.signal / 3) / 5)

    ToolFrame("Metal finder", paint, back, listOf("Measure", "Live data", "How it works"), tab, { tab = it }) {
        when (tab) {
            0 -> Pad(top = 12.dp) {
                Bullseye(e, Modifier.fillMaxWidth().height(300.dp))
                val (name, why) = e.verdict()
                Txt(name, T.title, paint.color, Modifier.padding(top = 12.dp)); Txt(why, T.body, m = Modifier.heightIn(min = 70.dp).padding(top = 2.dp))
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn("Zero in clear air", paint, Modifier.weight(1f)) { e.zero(); near = Double.NaN; far = Double.NaN }
                    Btn(if (beep) "Sound on" else "Sound off", m = Modifier.weight(.7f)) { beep = !beep; prefs.put("beep", if (beep) 1.0 else 0.0) }
                }
                Spacer(Modifier.height(16.dp)); Graph(listOf(Line(e.trail.copyOf(), paint.color, "Change")), "µT", Modifier.fillMaxWidth().height(130.dp), 12f, 0, true)
                Head("How deep?")
                Txt("Find the strongest spot and store it. Then put something non-metal of known thickness, such as a book, between phone and wall at the same spot and store again. How quickly the field fades gives the depth.", T.small, ink.dim, Modifier.padding(bottom = 6.dp))
                Dial("Spacer thickness", spacer, "mm", 1.0, 0, 5.0, 100.0) { spacer = it; prefs.put("spacer", it) }
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn(if (near.isNaN()) "Store at wall" else "At wall: ${near.f(1)} µT", m = Modifier.weight(1f)) { near = e.signal }
                    Btn(if (far.isNaN()) "Store on spacer" else "Spaced: ${far.f(1)} µT", m = Modifier.weight(1f), on = !near.isNaN()) { far = e.signal }
                }
                if (!near.isNaN() && !far.isNaN()) {
                    val d = Magnetics.depth(near, far, spacer)
                    if (d == null || far < max(1.5, e.noise * 3)) Txt("No usable depth. The spaced reading must be weaker than the first and still clearly above zero.", T.body, m = Modifier.padding(top = 14.dp))
                    else { Reading("${d.first.f(0)} to ${d.second.f(0)}", "mm", T.big, m = Modifier.padding(top = 14.dp)); Txt("From the back of the phone to the middle of the steel. The low figure fits a long bar or pipe, the high one a compact object such as a bolt.", T.small, ink.dim) }
                }
                Note(DRILL, paint)
            }
            1 -> Pad {
                val n = 300
                Graph(listOf(Line(mag.series(0, n), Paint.RED.color, "X"), Line(mag.series(1, n), Paint.GREEN.color, "Y"), Line(mag.series(2, n), Paint.BLUE.color, "Z")), "µT", Modifier.fillMaxWidth().height(210.dp), 10f)
                Spacer(Modifier.height(8.dp))
                Params(listOf(Param("Change, as a vector", "${e.signal.f(2)} µT", "compared in room directions, so turning the phone does not count"), Param("Change in total field", "${e.strength.f(2)} µT"), Param("Total field", "${e.total.f(1)} µT", "Earth alone is roughly 25 to 65"), Param("Peak since zero", "${e.peak.f(1)} µT"),
                    Param("Noise, 1 σ", "${e.noise.f(2)} µT"), Param("Sample rate", "${mag.rate().f(1)} Hz"), Param("Timing jitter", "${mag.jitterMs().f(2)} ms"), Param("Phone's own magnetism", if (mag.channels == 6) (3..5).joinToString(", ") { mag.last(it).f(1) } + " µT" else "not given", "Android's running estimate, frozen at zero"),
                    Param("Sensor", mag.sensor?.name ?: "–", mag.sensor?.vendor), Param("Resolution", mag.sensor?.let { "${(it.resolution * 1000).f(0)} nT" } ?: "–"), Param("Range", mag.sensor?.let { "± ${it.maximumRange.f(0)} µT" } ?: "–")))
            }
            else -> Lesson(Lessons.metal, paint)
        }
    }
}

/** Paint rings that fill outward with signal strength; the pointer shows which way the field is pulled. */
@Composable
private fun Bullseye(e: MagnetEngine, m: Modifier) {
    val k = ink; val red = Paint.RED.color; val tm = rememberTextMeasurer()
    Canvas(m) {
        val o = Offset(size.width / 2, size.height / 2); val r = min(size.width, size.height) / 2 - 6.dp.toPx()
        val level = (ln(1 + e.signal / 2) / ln(1 + 600 / 2.0)).toFloat().coerceIn(0f, 1f); val rings = 9
        for (i in 1..rings) { val rr = r * (.36f + .64f * i / rings); val a = (level * rings - (i - 1)).coerceIn(0f, 1f); drawCircle(k.line.copy(alpha = .45f), rr, o, style = Stroke(1.2.dp.toPx())); if (a > 0) drawCircle(red.copy(alpha = a * (1f - .45f * i / rings)), rr, o, style = Stroke(r * .64f / rings * .74f)) }
        val (x, y) = e.pull; val l = hypot(x, y)
        if (l > 3) { val d = Offset(x / l, -y / l); val q = Offset(-d.y, d.x); val a = o + d * (r * .345f); drawPath(Path().apply { val p = a; moveTo((p + d * 13.dp.toPx()).x, (p + d * 13.dp.toPx()).y); lineTo((p + q * 8.dp.toPx()).x, (p + q * 8.dp.toPx()).y); lineTo((p - q * 8.dp.toPx()).x, (p - q * 8.dp.toPx()).y); close() }, k.text) }
        val v = tm.measure(e.signal.f(if (e.signal < 100) 1 else 0), T.big.copy(color = k.text)); val u = tm.measure("µT change", T.tick.copy(color = k.dim))
        drawText(v, topLeft = o - Offset(v.size.width / 2f, v.size.height * .62f)); drawText(u, topLeft = o + Offset(-u.size.width / 2f, v.size.height * .34f))
    }
}

@Composable
fun WireScreen(prefs: Prefs, start: Int, back: () -> Unit) {
    val paint = Paint.RED; var tab by remember { mutableIntStateOf(start) }
    val (mag, _, _) = rememberMagnet()
    var hz by remember { mutableDoubleStateOf(prefs.num("hz", 60.0)) }; var volts by remember { mutableDoubleStateOf(prefs.num("volts", 230.0)) }; var pf by remember { mutableDoubleStateOf(prefs.num("pf", .95)) }
    var twin by remember { mutableStateOf(prefs.num("twin", 1.0) > 0) }; var dist by remember { mutableDoubleStateOf(prefs.num("wireMm", 30.0)) }; var gap by remember { mutableDoubleStateOf(prefs.num("coreMm", 6.0)) }
    var gain by remember { mutableDoubleStateOf(prefs.num("wireGain", 1.0)) }; var ask by remember { mutableStateOf(false) }
    val tick by rememberTick(250); val m = remember(tick, hz) { mains(mag, hz) }
    val trail = remember { ArrayList<Float>() }; remember(tick) { m?.let { trail += it.rms.toFloat(); if (trail.size > 120) trail.removeAt(0) }; tick }
    val live = m != null && m.snr > 3.5 && m.rms > .12
    val r = dist / 1000; val b = (m?.rms ?: 0.0) * gain
    val amps = if (twin) Magnetics.twinCoreAmps(b, max(r, gap / 1000), gap / 1000) else Magnetics.singleCoreAmps(b, r); val watts = amps * volts * pf

    ToolFrame("Live wire", paint, back, listOf("Measure", "Live data", "How it works"), tab, { tab = it }) {
        when (tab) {
            0 -> Pad {
                Txt("Mains field at ${hz.f(0)} Hz", T.small, ink.dim); Reading((m?.rms ?: Double.NaN).f(2), "µT rms", color = if (live) paint.color else ink.text)
                Txt(when { m == null -> "Collecting two seconds of samples"; m.blind -> "This phone samples the field ${m.fs.f(0)} times a second, which lands on a blind spot for ${hz.f(0)} Hz. Treat any reading as unreliable."; live -> "Hum ${m.snr.f(0)} times above the background. A wire here is carrying current."; else -> "No hum above the background. Wires without current, or too deep, do not show." }, T.body, m = Modifier.heightIn(min = 70.dp).padding(top = 4.dp))
                Pick(listOf(60.0 to "60 Hz, Saudi Arabia", 50.0 to "50 Hz, Egypt"), hz, paint, Modifier.padding(top = 10.dp)) { hz = it; prefs.put("hz", it); trail.clear() }
                Head("Estimated load")
                if (live) Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) { Reading(amps.f(if (amps < 10) 2 else 1), "A", T.big); Reading(watts.f(0), "W", T.big) } else Txt("Shows once a hum is found.", T.body, ink.dim)
                Txt(if (gain == 1.0) "Uncalibrated: could be out by several times." else "Calibrated against a known load. Only holds for the same cable, distance and phone position.", T.small, ink.dim, Modifier.padding(top = 2.dp, bottom = 10.dp))
                Pick(listOf(true to "Twin cable", false to "Single core"), twin, paint) { twin = it; prefs.put("twin", if (it) 1.0 else 0.0) }
                Spacer(Modifier.height(6.dp))
                Dial("Distance to wire", dist, "mm", 5.0, 0, 5.0, 300.0) { dist = it; prefs.put("wireMm", it) }
                if (twin) Dial("Between the two cores", gap, "mm", .5, 1, 1.0, 50.0) { gap = it; prefs.put("coreMm", it) }
                Dial("Voltage", volts, "V", 1.0, 0, 10.0, 1000.0) { volts = it; prefs.put("volts", it) }
                Dial("Power factor", pf, "", .05, 2, .1, 1.0) { pf = it; prefs.put("pf", it) }
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn("Calibrate with a known load", m = Modifier.weight(1f), on = live) { ask = true }; if (gain != 1.0) Btn("Reset", m = Modifier.weight(.45f)) { gain = 1.0; prefs.put("wireGain", 1.0) } }
                Note(DRILL, paint)
            }
            1 -> Pad {
                Graph(listOf(Line(trail.toFloatArray(), paint.color, "Mains field")), "µT rms", span = .5f, dec = 2, zero = true, tail = "last 30 s")
                Txt("Raw samples", T.small, ink.dim, Modifier.padding(top = 14.dp, bottom = 6.dp)); Graph(listOf(Line(mag.series(0, 60), Paint.YELLOW.color, "X")), "µT", Modifier.fillMaxWidth().height(130.dp), 3f)
                Spacer(Modifier.height(8.dp))
                Params(listOf(Param("Sample rate", "${m?.fs?.f(2) ?: "–"} Hz"), Param("Samples in the fit", "${m?.n ?: 0}"), Param("${hz.f(0)} Hz appears at", "${m?.alias?.f(2) ?: "–"} Hz", "sampled too slowly to see directly, so it folds down"), Param("Above background", "${m?.snr?.f(1) ?: "–"} ×", "background is taken 4 to 7 Hz either side"), Param("Timing jitter", "${mag.jitterMs().f(2)} ms"), Param("Calibration gain", gain.f(2)), Param("Formula in use", if (twin) "I = 5 B (r² − s²/4) / s" else "I = 5 B r", "B in µT rms, r and s in metres")))
            }
            else -> Lesson(Lessons.wire, paint)
        }
    }
    if (ask) Ask("Load on this wire now", "", "W", true, { ask = false }) { s -> s.replace(',', '.').toDoubleOrNull()?.let { if (it > 0 && watts > 0) { gain = (gain * it / watts).coerceIn(.01, 1000.0); prefs.put("wireGain", gain) } }; ask = false }
}

private val known = listOf("Steel", "Stainless", "Copper", "Aluminium", "Brass", "Wood", "Gypsum board", "Concrete", "Block wall", "Tile", "Glass", "Plastic")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MaterialScreen(prefs: Prefs, start: Int, back: () -> Unit) {
    val c = LocalContext.current; val scope = rememberCoroutineScope(); val paint = Paint.RED; var tab by remember { mutableIntStateOf(start) }
    val (_, e, _) = rememberMagnet()
    var sig by remember { mutableStateOf<TapSignature?>(if (Demo.on) Ear.demo() else null) }; var field by remember { mutableDoubleStateOf(0.0) }; var busy by remember { mutableStateOf(false) }; var level by remember { mutableFloatStateOf(0f) }; var msg by remember { mutableStateOf("") }
    var set by remember { mutableStateOf(prefs.taps) }; var label by remember { mutableStateOf("Steel") }; var other by remember { mutableStateOf(false) }; val labels = (known + set.map { it.label }).distinct()
    fun vec(s: TapSignature) = s.vector() + (ln(1 + field / 3) * 1.6)
    fun listen() { busy = true; msg = ""; scope.launch { val s = Ear.knock(c) { level = it }; field = if (e.signal < max(2.5, e.noise * 4)) 0.0 else e.signal; if (s != null) sig = s else msg = "No knock heard. Tap once, firmly, close to the phone."; busy = false } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) listen() else msg = "The microphone is needed to hear the knock. Sound is analysed on the phone and never stored." }

    ToolFrame("Material", paint, back, listOf("Measure", "Live data", "How it works"), tab, { tab = it }) {
        when (tab) {
            0 -> Pad {
                val s = sig
                if (s == null) Txt("Rest the phone on the surface, press Listen, then knock once beside it with a coin or knuckle.", T.body)
                else {
                    val (g, familiar) = Knn.classify(vec(s), set)
                    if (g.isEmpty() || familiar < .25) { Txt(if (set.isEmpty()) "First guess, untaught" else "Unlike anything you have taught", T.small, ink.dim); Txt(roughTapGuess(s), T.title, paint.color, Modifier.padding(top = 2.dp)); Txt("Teach it your own samples below for a firmer answer.", T.small, ink.dim, Modifier.padding(top = 4.dp)) }
                    else { Txt("Closest to your samples", T.small, ink.dim); Txt(g[0].label, T.hero.copy(fontSize = T.big.fontSize * 1.3f, lineHeight = T.big.lineHeight * 1.3f), paint.color); g.take(3).forEach { Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) { Txt(it.label, T.small, m = Modifier.width(110.dp)); Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(3.dp)).background(ink.slab)) { Box(Modifier.fillMaxHeight().fillMaxWidth(it.share.toFloat()).background(paint.color)) }; Txt("${(it.share * 100).f(0)}%", T.data, m = Modifier.width(52.dp).padding(start = 10.dp)) } }; Txt("Familiarity ${(familiar * 100).f(0)}%", T.small, ink.dim) }
                    Txt(if (field > 0) "Magnetic change ${field.f(1)} µT: there is steel or iron in it." else "No magnetic change, so probably not ordinary steel.", T.body, m = Modifier.padding(top = 8.dp))
                    Spacer(Modifier.height(14.dp)); Knock(s, Modifier.fillMaxWidth().height(130.dp))
                }
                Box(Modifier.padding(top = 14.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(ink.slab)) { if (busy) Box(Modifier.fillMaxHeight().fillMaxWidth(sqrt(level * 8).coerceIn(.02f, 1f)).background(paint.color)) }
                Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn(if (busy) "Listening, knock now" else "Listen", paint, Modifier.weight(1f), !busy) { if (c.granted(Manifest.permission.RECORD_AUDIO)) listen() else ask.launch(Manifest.permission.RECORD_AUDIO) }
                    Btn("Zero magnet", m = Modifier.weight(.62f)) { e.zero() }
                }
                if (msg.isNotEmpty()) Txt(msg, T.small, m = Modifier.padding(top = 10.dp))
                Head("Teach it")
                Txt("Knock on something you know, choose its name and store it. Four or five knocks each, in different spots, work well.", T.small, ink.dim, Modifier.padding(bottom = 10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    labels.forEach { l -> val n = set.count { it.label == l }; val a = l == label
                        Box(Modifier.heightIn(min = 42.dp).clip(RoundedCornerShape(6.dp)).background(if (a) ink.raised else ink.slab).border(1.5.dp, if (a) paint.color else Color.Transparent, RoundedCornerShape(6.dp)).selectable(a, role = Role.RadioButton) { label = l }.padding(horizontal = 12.dp), Alignment.Center) { Txt(if (n > 0) "$l  $n" else l, T.small, if (a) ink.text else ink.dim) } }
                    Box(Modifier.heightIn(min = 42.dp).clip(RoundedCornerShape(6.dp)).background(ink.slab).clickable { other = true }.padding(horizontal = 12.dp), Alignment.Center) { Txt("Add a name", T.small, ink.dim) }
                }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn("Store as $label", m = Modifier.weight(1f), on = sig != null && !Demo.on) { set = set + Sample(label, vec(sig!!)); prefs.taps = set; sig = null; msg = "Stored. Knock again for the next one." }
                    if (set.any { it.label == label }) Btn("Forget $label", m = Modifier.weight(.8f)) { set = set.filter { it.label != label }; prefs.taps = set }
                }
            }
            1 -> Pad {
                val s = sig; if (s == null) Txt("Knock once to fill this in.", T.body) else {
                    Spectrum(s, Modifier.fillMaxWidth().height(190.dp)); Spacer(Modifier.height(8.dp))
                    Params(listOf(Param("Loudest pitch", "${s.peakHz.f(0)} Hz"), Param("Centre of the spectrum", "${s.centroidHz.f(0)} Hz", "harder surfaces push this up"), Param("Fades by 20 dB in", "${s.decayMs.f(0)} ms", "metal rings, wood and gypsum swallow the sound"), Param("Magnetic change", "${field.f(1)} µT")) +
                        s.bands.mapIndexed { i, b -> Param("${Tap.bandEdges[i].f(0)} to ${Tap.bandEdges[i + 1].f(0)} Hz", "${b.f(1)} dB") } + Param("Samples stored", "${set.size}", set.groupBy { it.label }.map { "${it.key} ${it.value.size}" }.joinToString(", ").ifEmpty { null })) }
            }
            else -> Lesson(Lessons.material, paint)
        }
    }
    if (other) Ask("Name of the material", "", onClose = { other = false }) { if (it.isNotBlank()) { label = it.trim().take(24); if (label !in labels) msg = "Knock, then press Store as $label." }; other = false }
}

@Composable private fun Knock(s: TapSignature, m: Modifier) { val k = ink; val red = Paint.RED.color; Canvas(m.clip(RoundedCornerShape(6.dp)).background(k.slab)) {
    val top = s.wave.maxOf { abs(it) }.coerceAtLeast(1e-6f); val dx = size.width / s.wave.size
    s.wave.forEachIndexed { i, v -> val h = (abs(v) / top) * size.height * .44f; drawLine(red, Offset(dx * (i + .5f), size.height / 2 - h - 1), Offset(dx * (i + .5f), size.height / 2 + h + 1), dx * .62f, StrokeCap.Round) } } }

@Composable private fun Spectrum(s: TapSignature, m: Modifier) { val k = ink; val red = Paint.RED.color; val tm = rememberTextMeasurer(); Canvas(m.clip(RoundedCornerShape(6.dp)).background(k.slab)) {
    val b = 24.dp.toPx(); val dx = size.width / s.spectrum.size; val h = size.height - b - 10.dp.toPx()
    s.spectrum.forEachIndexed { i, v -> val y = (v + 60) / 60 * h; drawRect(red, Offset(dx * i + 1, size.height - b - y), Size(dx - 1.5f, y)) }
    for (f in listOf(100, 300, 1000, 3000, 10000)) { val x = (ln(f / 80.0) / ln(250.0) * size.width).toFloat(); val g = tm.measure(if (f >= 1000) "${f / 1000} kHz" else "$f Hz", T.tick.copy(color = k.dim)); drawText(g, topLeft = Offset((x - g.size.width / 2).coerceIn(4f, size.width - g.size.width - 4f), size.height - b + 4.dp.toPx())) } } }
