package com.ab0x.spatial.ui

import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.ab0x.spatial.Keys
import com.ab0x.spatial.core.*
import com.ab0x.spatial.device.*
import kotlinx.coroutines.delay
import kotlin.math.*

private fun side(rel: Double): String { val a = ((rel + 540) % 360) - 180; val d = abs(a).roundToInt(); return when { d <= 12 -> "Straight ahead"; d >= 168 -> "Behind you"; a > 0 -> if (d > 100) "Behind, to the right, $d°" else "To the right, $d°"; else -> if (d > 100) "Behind, to the left, $d°" else "To the left, $d°" } }

@Composable
fun PartnerScreen(prefs: Prefs, start: Int, back: () -> Unit) {
    val c = LocalContext.current; val paint = Paint.PURPLE; var tab by remember { mutableIntStateOf(start) }
    ToolFrame("Find a partner", paint, back, listOf("Measure", "Live data", "How it works"), tab, { tab = it }) {
        if (tab == 2) { Lesson(Signals.partner, paint); return@ToolFrame }
        Gate(Perms.place + Perms.blue + Perms.wifi, "Both phones open this screen. They announce themselves over Bluetooth and Wi-Fi to phones that have this tool open, and to nothing else. Closing the screen stops it. Android asks for location because signals can reveal it; the app does not record any.", paint, Perms.place + Perms.blue) {
            val eng = remember { PartnerEngine(c, prefs) }; val sweep = remember { Sweep() }; val rot = rememberStream(Sensor.TYPE_ROTATION_VECTOR); val acc = rememberStream(Sensor.TYPE_GRAVITY)
            val demoPeer = remember { Peer(42).apply { hello = Hello(42, "Pixel 8", true, false, 1, 0, 0.0) } }; val r = remember { FloatArray(9) }; val o = remember { FloatArray(3) }
            fun heading(): Double { if (!rot.live) return Double.NaN; SensorManager.getRotationMatrixFromVector(r, FloatArray(min(4, max(3, rot.channels))) { rot.last(it) }); SensorManager.getOrientation(r, o); return (Math.toDegrees(o[0].toDouble()) + 360) % 360 }
            WhileShown(Demo.on, start = { if (!Demo.on) { eng.onPacket = { p, v -> if (p === eng.nearest()) { val h = heading(); if (!h.isNaN()) sweep.add(h, v.toDouble()) } }; if (Demo.rehearse) eng.wantSound = true; eng.start() } else { val g = java.util.Random(5); for (h in 0 until 300) sweep.add(h.toDouble(), -62 + 7 * cos(Math.toRadians(h - 95.0)) + g.nextGaussian() * 1.6) } }, stop = { eng.stop() })
            var earSign by remember { mutableDoubleStateOf(prefs.num("earSign", -1.0)) }; val span = remember { RadioParts.micSpan(c) ?: .14 }; var sound by remember { mutableStateOf(Demo.on) }; var quiet by remember { mutableStateOf(eng.quiet) }; var ask by remember { mutableStateOf(false) }; var trimAsk by remember { mutableStateOf(false) }
            val t by rememberTick(80); val p = if (Demo.on) demoPeer else if (t >= 0) eng.nearest() else null
            if (Demo.on) { val now = android.os.SystemClock.elapsedRealtime(); val d = 3.6 + .25 * sin(t / 25.0); demoPeer.apply { seen = now; rssi = -57 - 24 * log10(d) - 2; wifiM = d + .35; wifiSd = .4; wifiAt = now; soundM = d; soundAt = now; lag = 13.2; clear = 84.0; packets = 1200 } }
            val src = p?.let { if (Demo.on) listOf(RangeSource("Bluetooth strength", 4.5, 2.4), RangeSource("Wi-Fi flight time", it.wifiM, .8), RangeSource("Sound", it.soundM, .08)) else eng.sources(it) } ?: emptyList(); val best = Ranging.fuse(src)
            val h = heading(); val b = remember(t / 4) { sweep.bearing() }; val rel = if (b != null && !h.isNaN() && b.depth > 1.2) ((b.deg - h + 540) % 360) - 180 else Double.NaN
            val gx = acc.last(0); val flat = abs(gx) > 6; val ear = p?.lag?.takeIf { !it.isNaN() && android.os.SystemClock.elapsedRealtime() - p.soundAt < 6000 }?.let { SoundRanger.angle(it * earSign, RATE, span) }

            if (tab == 0) Pad(top = 10.dp) {
                Scope(p != null, rel, b, sweep.bins(), h, best?.d, Modifier.fillMaxWidth().height(330.dp))
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Bottom) { Reading(best?.d?.f(if (best.sigma < .3) 2 else 1) ?: "–", "m", m = Modifier.weight(1f)); Txt(best?.let { "± ${if (it.sigma < 1) "${(it.sigma * 100).f(0)} cm" else "${it.sigma.f(1)} m"}" } ?: "", T.mid, ink.dim, Modifier.padding(bottom = 14.dp)) }
                Txt(when { p == null -> "Looking for a partner"; rel.isNaN() -> "${p.name} is here"; else -> side(rel) }, T.title, if (p == null) ink.text else paint.color)
                Txt(when { p == null -> eng.blueNote?.let { "$it, then come back here." } ?: "Open this same screen on the other phone."; rel.isNaN() -> "Now turn once, slowly, right round. Take about 20 seconds. ${(sweep.covered * 100).f(0)}% done."; else -> "${p.name}. Direction is good to about ${b!!.sigma.f(0)}°. Turn again after either of you moves." }, T.body, m = Modifier.heightIn(min = 48.dp).padding(top = 2.dp))
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn("New turn", paint, Modifier.weight(1f)) { sweep.clear() }; Btn("My name: ${eng.name}", m = Modifier.weight(1f)) { ask = true } }
                Head("Three ways of knowing how far"); Ways(src, best, listOf("Bluetooth strength" to "Weaker means further. Rough", "Wi-Fi flight time" to "Radio there and back, no router needed", "Sound" to "Chirps both ways. The most exact"))
                Gate(Perms.mic, "To measure by sound, the phones chirp at each other and listen. Allow the microphone to add it.", paint) { Column {
                    SwitchRow("Measure with sound", "Sharpens distance to about a hand's width, up to roughly 10 m", sound, paint) { sound = it; eng.wantSound = it; eng.announce() }
                    if (sound) { Pick(listOf(false to "Audible, reaches further", true to "High pitch, quieter"), quiet, paint) { quiet = it; eng.quiet = it; prefs.put("chirpQuiet", if (it) 1.0 else 0.0); eng.announce() }; Txt(if (Demo.on) "Chirping" else eng.soundNote + if (c.mediaMuted()) ". Media volume is at zero: turn it up." else "", T.small, ink.dim, Modifier.padding(top = 8.dp)) } } }
                Head("Left or right by ear"); Txt(when { eng.twoEars == false && !Demo.on -> "This phone gives apps only one microphone, so it cannot tell sides by sound."; ear == null -> "With sound on, the two microphones hear each chirp at slightly different moments. That gives a side at once, without turning round."; !flat && !Demo.on -> "Hold the phone on its side, screen facing you, to hear left from right."; else -> { val left = if (Demo.on || gx > 0) ear > 0 else ear < 0; if (abs(ear) < 8) "Dead centre, in front of or behind you" else "${if (left) "Left" else "Right"}, ${abs(ear).f(0)}°" } }, if (ear != null && (flat || Demo.on)) T.title else T.body, if (ear != null && (flat || Demo.on)) paint.color else ink.text)
                if (ear != null) Row(Modifier.padding(top = 10.dp)) { Btn("Point the top end at them, then set", m = Modifier.fillMaxWidth()) { p!!.lag.let { if (abs(it) > 3) { earSign = if (it < 0) -1.0 else 1.0; prefs.put("earSign", earSign) } } } }
            } else Pad {
                Params(listOf(Param("Partner", p?.name ?: "none", p?.let { "id ${(it.id.toLong() and 0xFFFFFFFFL).toString(16)}" }), Param("Phones in sight", if (Demo.on) "1" else "${eng.peers.values.count { it.here }}"), Param("Distance, combined", best?.let { "${it.d.f(2)} ± ${it.sigma.f(2)} m" } ?: "–", best?.name?.lowercase()), Param("Heading", if (h.isNaN()) "–" else "${h.roundToInt() % 360}°", "magnetic"), Param("Bearing to partner", b?.let { "${it.deg.f(0)} ± ${it.sigma.f(0)}°" } ?: "–"), Param("Front to back difference", b?.let { "${(2 * it.depth).f(1)} dB" } ?: "–", "how much your body shades the antenna"), Param("Turn covered", "${(sweep.covered * 100).f(0)} %"),
                    Param("Bluetooth strength", "${(p?.rssi ?: Double.NaN).f(1)} dBm", "${p?.packets ?: 0} packets"), Param("Expected at 1 m", "${eng.atOne.f(0)} dBm"), Param("Wi-Fi flight time", p?.takeIf { !it.wifiM.isNaN() }?.let { "${it.wifiM.f(2)} ± ${it.wifiSd.f(2)} m" } ?: "–", if (Demo.on) "Measuring" else eng.wifiNote), Param("Sound flight", p?.takeIf { !it.soundM.isNaN() }?.let { "${it.soundM.f(3)} m" } ?: "–", if (Demo.on) "Leading the chirps" else eng.soundNote), Param("Chirp above noise", p?.takeIf { it.clear > 0 }?.let { "${it.clear.f(0)} ×" } ?: "–"), Param("Lag between microphones", p?.takeIf { !it.lag.isNaN() }?.let { "${it.lag.f(2)} samples" } ?: "–", "${(span * 100).f(1)} cm apart, at most ${(span / 343 * RATE).f(0)} samples"), Param("Microphone feed", if (Demo.on) "–" else eng.micSource)))
                Head("Calibrate"); Txt("Stand the phones 1 metre apart in the open, screens facing you, and touch the button. It corrects Bluetooth strength, and sound if it is on.", T.small, ink.dim, Modifier.padding(bottom = 10.dp)); Btn("We are 1 metre apart", paint, Modifier.fillMaxWidth(), p != null && !Demo.on) { p!!.let { q -> eng.atOne = q.rssi; prefs.put("partnerAtOne", q.rssi); if (!q.soundM.isNaN()) { eng.soundTrim += 1 - q.soundM; prefs.put("soundTrim", eng.soundTrim) } }; trimAsk = true }; if (trimAsk) Txt("Stored.", T.small, m = Modifier.padding(top = 8.dp))
            }
            if (ask) Ask("Name shown to your partner", eng.name, onClose = { ask = false }) { if (it.isNotBlank()) eng.rename(it.take(12)); ask = false }
        }
    }
}

/** A round scope that turns with you. Petals show strength in each direction faced; the arrow is the answer. */
@Composable
private fun Scope(found: Boolean, rel: Double, b: Sweep.Bearing?, bins: DoubleArray, h: Double, d: Double?, m: Modifier) {
    val k = ink; val tm = rememberTextMeasurer(); val v = Paint.PURPLE.color; val show = remember { mutableDoubleStateOf(0.0) }; if (!rel.isNaN()) { val e = ((rel - show.doubleValue + 540) % 360) - 180; show.doubleValue += e * .25 }
    val have = bins.filter { !it.isNaN() }; val lo = have.minOrNull() ?: 0.0; val hi = max(have.maxOrNull() ?: 1.0, lo + 6)
    Canvas(m) {
        val o = center; val r = min(size.width, size.height) / 2 - 10.dp.toPx(); for (i in 1..3) drawCircle(k.line.copy(alpha = if (i == 3) 1f else .5f), r * i / 3, o, style = Stroke(1.3.dp.toPx()))
        if (!h.isNaN()) for (i in 0 until 36) { val s = bins[i]; if (s.isNaN()) continue; val a = Math.toRadians(i * 10 + 5 - h - 90); val q = (.3 + .62 * (s - lo) / (hi - lo)).toFloat(); val u = Offset(cos(a).toFloat(), sin(a).toFloat()); drawLine(v.copy(alpha = .2f + .45f * q), o + u * (r * .3f), o + u * (r * max(.33f, q)), r * .1f, StrokeCap.Round) }
        drawPath(Path().apply { moveTo(o.x, o.y - r - 2.dp.toPx()); lineTo(o.x - 8.dp.toPx(), o.y - r + 12.dp.toPx()); lineTo(o.x + 8.dp.toPx(), o.y - r + 12.dp.toPx()); close() }, k.dim)
        if (!rel.isNaN()) rotate(show.doubleValue.toFloat(), o) { val t = o.y - r * .94f; drawLine(k.text, Offset(o.x, o.y - r * .34f), Offset(o.x, t + 12.dp.toPx()), 5.dp.toPx(), StrokeCap.Round); drawPath(Path().apply { moveTo(o.x, t - 4.dp.toPx()); lineTo(o.x - 13.dp.toPx(), t + 20.dp.toPx()); lineTo(o.x + 13.dp.toPx(), t + 20.dp.toPx()); close() }, k.text) }
        drawCircle(k.ground, r * .3f, o); drawCircle(if (found) v else k.line, r * .3f, o, style = Stroke(3.dp.toPx())); val g = tm.measure(d?.let { it.f(1) } ?: "–", T.big.copy(color = k.text)); val u = tm.measure("metres", T.tick.copy(color = k.dim)); drawText(g, topLeft = o - Offset(g.size.width / 2f, g.size.height * .62f)); drawText(u, topLeft = o + Offset(-u.size.width / 2f, g.size.height * .3f))
    }
}

@Composable
private fun Ways(l: List<RangeSource>, best: RangeSource?, all: List<Pair<String, String>>) { val k = ink; val c = Paint.PURPLE.color; val top = ceil(max(4.0, l.maxOfOrNull { it.d + it.sigma } ?: 4.0))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 10.dp)) { for ((n, w) in all) { val s = l.firstOrNull { it.name == n }
        Column { Row { Column(Modifier.weight(1f)) { Txt(n, T.strong); Txt(w, T.tick, ink.dim) }; Txt(s?.let { "${it.d.f(2)} m" } ?: "–", T.data, if (s == null) ink.dim else ink.text) }
            Canvas(Modifier.fillMaxWidth().padding(top = 5.dp).height(14.dp)) { drawLine(k.line, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.5.dp.toPx()); fun x(d: Double) = (d / top).toFloat().coerceIn(0f, 1f) * size.width
                if (s != null) { drawLine(c.copy(alpha = .4f), Offset(x(s.d - s.sigma), size.height / 2), Offset(x(s.d + s.sigma), size.height / 2), 8.dp.toPx()); drawCircle(c, 5.dp.toPx(), Offset(x(s.d), size.height / 2)) }; if (best != null) drawLine(k.text, Offset(x(best.d), 0f), Offset(x(best.d), size.height), 2.dp.toPx()) } } } } }

private class Cell(val loss: Double, val magnet: Double)

@Composable
fun WallScreen(prefs: Prefs, start: Int, back: () -> Unit) {
    val c = LocalContext.current; val paint = Paint.PURPLE; var tab by remember { mutableIntStateOf(start) }; val cols = 5; var rows by remember { mutableIntStateOf(5) }
    ToolFrame("Behind the wall", paint, back, listOf("Measure", "Live data", "How it works"), tab, { tab = it }) {
        if (tab == 2) { Lesson(Signals.wall, paint); return@ToolFrame }
        Gate(Perms.place + Perms.blue + Perms.wifi, "This tool compares how strongly a transmitter comes through each part of a wall. Reading signal strength needs the nearby devices and location permissions.", paint, Perms.place + Perms.blue) {
            val ear = remember { RadioEar(c) }; val eng = remember { PartnerEngine(c, prefs) }; val (mag, magnet, _) = rememberMagnet(); val hits = remember { HashMap<String, ArrayDeque<Pair<Long, Double>>>() }
            WhileShown(Demo.on, start = { if (!Demo.on) { ear.onBlue = { id, v, _ -> synchronized(hits) { hits.getOrPut(id) { ArrayDeque() }.apply { addLast(android.os.SystemClock.elapsedRealtime() to v.toDouble()); while (size > 60) removeFirst() } } }; eng.onPacket = { p, v -> synchronized(hits) { hits.getOrPut("partner ${p.id}") { ArrayDeque() }.apply { addLast(android.os.SystemClock.elapsedRealtime() to v.toDouble()); while (size > 60) removeFirst() } } }; ear.start(setOf(Kind.BLUETOOTH)); eng.start() } }, stop = { ear.stop(); eng.stop(); ear.onBlue = null })
            val t by rememberTick(150); var pick by remember { mutableStateOf("") }; var choose by remember { mutableStateOf(false) }; var ref by remember { mutableDoubleStateOf(if (Demo.on) -46.0 else Double.NaN) }; var cells by remember { mutableStateOf(if (Demo.on) demoWall() else emptyMap()) }; var at by remember { mutableIntStateOf(if (Demo.on) 17 else 0) }; var look by remember { mutableIntStateOf(if (Demo.on) 7 else -1) }; var layer by remember { mutableIntStateOf(0) }; var thick by remember { mutableDoubleStateOf(15.0) }
            val partner = if (t >= 0) eng.nearest() else null; val devices = if (t >= 0 && !Demo.on) ear.list(Kind.BLUETOOTH, 5000) else emptyList(); val link = if (t >= 0 && !Demo.on) ear.link() else null
            val from = when { Demo.on -> "demo"; pick.isNotEmpty() -> pick; partner != null -> "partner ${partner.id}"; else -> "" }
            val title = when { Demo.on -> "Pixel 8, partner phone"; from == "wifi" -> "Your Wi-Fi router"; from.startsWith("partner") -> "${partner?.name ?: "Partner"}, partner phone"; from.isEmpty() -> "None chosen"; else -> devices.firstOrNull { it.id == from }?.name ?: "Bluetooth device" }
            val now = if (Demo.on) -52.0 + 2 * sin(t / 9.0) else if (from == "wifi") link?.rssi?.toDouble() ?: Double.NaN else synchronized(hits) { val z = android.os.SystemClock.elapsedRealtime(); hits[from]?.filter { z - it.first < 1300 }?.map { it.second }?.sorted()?.let { if (it.size < 2) Double.NaN else it.drop(it.size / 4).average() } ?: Double.NaN }
            val ghz = if (from == "wifi") (link?.frequency ?: 2440) / 1000.0 else 2.44; val loss = ref - now; val mg = if (Demo.on) 3.0 else if (magnet.zeroed) (if (magnet.signal < max(2.5, magnet.noise * 4)) 0.0 else magnet.signal) else 0.0; val n = cols * rows
            fun store() { if (!loss.isNaN() && at < n) { cells = cells + (at to Cell(loss, mg)); look = at; at = (at + 1).let { k -> (k until n).firstOrNull { it !in cells } ?: n } } }
            val go by rememberUpdatedState(::store); DisposableEffect(Unit) { Keys.hold = { if (it) go() }; onDispose { Keys.hold = null } }

            if (tab == 0) Pad(top = 14.dp) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(ink.slab).clickable { choose = !choose }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Txt("Transmitter behind the wall", T.tick, ink.dim); Txt(title, T.strong) }; Txt(if (now.isNaN()) "–" else "${now.f(0)} dBm", T.mid) }
                if (choose || from.isEmpty()) Column(Modifier.padding(top = 6.dp)) { val opts = listOfNotNull(partner?.let { Triple("partner ${it.id}", "${it.name}, partner phone", it.rssi) }) + devices.take(6).map { Triple(it.id, it.name, it.dbm) } + listOfNotNull(link?.let { Triple("wifi", "Your Wi-Fi router, slower to react", it.rssi.toDouble()) })
                    if (opts.isEmpty()) Txt(ear.notes[Kind.BLUETOOTH] ?: "Looking for transmitters. Best: put a second phone behind the wall with Find a partner open.", T.body, m = Modifier.padding(vertical = 8.dp)); opts.forEach { (id, nm, v) -> Row(Modifier.fillMaxWidth().clickable { pick = id; choose = false; ref = Double.NaN; cells = emptyMap(); at = 0 }.padding(vertical = 11.dp)) { Txt(nm, T.body, if (id == from) paint.color else ink.text, Modifier.weight(1f), 1); Txt("${v.f(0)} dBm", T.data) } } }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn(if (ref.isNaN()) "Set open air" else "Open air: ${ref.f(0)} dBm", if (ref.isNaN()) paint else null, Modifier.weight(1f), !now.isNaN()) { ref = now; magnet.zero() }; Btn("Clear map", m = Modifier.weight(.7f), on = cells.isNotEmpty()) { cells = emptyMap(); at = 0; look = -1 } }
                Txt(if (ref.isNaN()) "First hold the phone as far from the transmitter as the wall will be, with nothing between, away from metal, and touch Set open air." else if (at < n) "Hold the phone flat on the marked cell and touch Store, or press a volume key." else "Every cell is stored. Touch one to read it.", T.small, ink.dim, Modifier.padding(top = 8.dp, bottom = 10.dp))
                Grid(cells, cols, rows, at, look, layer, Modifier.fillMaxWidth().aspectRatio(cols / (rows * .82f))) { if (it in cells) look = it else at = it }
                Pick(listOf(0 to "Radio blocked", 1 to "Magnetism"), layer, paint, Modifier.padding(top = 10.dp)) { layer = it }
                Btn(if (loss.isNaN()) "Store cell" else "Store cell: ${loss.f(0)} dB, ${mg.f(0)} µT", paint, Modifier.fillMaxWidth().padding(top = 10.dp), !loss.isNaN() && at < n) { store() }
                cells[look]?.let { x -> val (a, w) = wallVerdict(x.loss, x.magnet); Txt(a, T.title, paint.color, Modifier.padding(top = 18.dp)); Txt(w, T.body); Txt("Blocks ${x.loss.f(1)} dB. Magnetic change ${x.magnet.f(0)} µT.", T.small, ink.dim, Modifier.padding(top = 4.dp)) }
                Dial("Rows", rows.toDouble(), "", 1.0, 0, 3.0, 9.0) { rows = it.toInt(); at = (0 until cols * rows).firstOrNull { k -> k !in cells } ?: cols * rows }
                Note("A sketch, not a scan. Never use it to decide a spot is safe to drill or that a wire is dead.", paint)
            } else Pad {
                Params(listOf(Param("Strength now", "${now.f(1)} dBm", "average of the last second"), Param("Open air", "${ref.f(1)} dBm"), Param("Blocked", "${loss.f(1)} dB", if (loss.isNaN()) null else "${(100 * 10.0.pow(-loss / 10)).coerceAtMost(999.0).f(0)} % of the power gets through"), Param("Magnetic change", "${magnet.signal.f(1)} µT"), Param("Frequency", "${ghz.f(2)} GHz", "wavelength ${Freq.wavelengthCm(ghz * 1000).f(1)} cm: detail finer than half of that is lost"), Param("Cells stored", "${cells.size} of $n"), Param("Magnetometer", "${mag.rate().f(0)} Hz")))
                Head("What walls normally block"); Txt("Straight through, at ${ghz.f(2)} GHz.", T.small, ink.dim); Dial("Masonry thickness", thick, "cm", 1.0, 0, 2.0, 60.0) { thick = it }
                Params(Stuff.entries.map { s -> val cm = if (s == Stuff.BRICK || s == Stuff.CONCRETE) thick else s.cm; Param("${s.title}, ${cm.f(if (cm < 5) 1 else 0)} cm", "${s.loss(cm, ghz).f(1)} dB", null) } + Param("Any metal sheet", "practically all")); Txt("Worked out from the material tables in ITU-R P.2040-3.", T.small, ink.dim, Modifier.padding(top = 8.dp))
            }
        }
    }
}

private fun demoWall() = (0 until 17).associateWith { i -> val x = i % 5; val g = java.util.Random(i.toLong()).nextGaussian(); if (x == 2) Cell(11 + g, 38 + 4 * g) else if (i in listOf(8, 9, 13, 14)) Cell(15 + g, .0) else Cell(2 + g, .0) }

@Composable
private fun Grid(cells: Map<Int, Cell>, cols: Int, rows: Int, at: Int, look: Int, layer: Int, m: Modifier, tap: (Int) -> Unit) { val k = ink; val tm = rememberTextMeasurer(); val mark = Paint.PURPLE.color
    Column(m, verticalArrangement = Arrangement.spacedBy(5.dp)) { for (y in 0 until rows) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) { for (x in 0 until cols) { val i = y * cols + x; val e = cells[i]
        Canvas(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(5.dp)).clickable { tap(i) }) { val q = e?.let { if (layer == 0) it.loss / 18 else ln(1 + it.magnet) / ln(80.0) }?.coerceIn(0.0, 1.0)
            drawRect(if (q == null) k.slab else Color(Fall.ramp[(22 + q * 205).toInt()])); if (e != null) { val g = tm.measure(if (layer == 0) e.loss.f(0) else e.magnet.f(0), T.mid.copy(color = if (q!! > .62) Color(0xFF15181B) else Color.White)); drawText(g, topLeft = center - Offset(g.size.width / 2f, g.size.height / 2f)) }
            if (i == at) { target(mark, center, 9.dp.toPx(), 2.5.dp.toPx(), .5f, 1.6f) }; if (i == look && e != null) drawRoundRect(k.text, style = Stroke(5.dp.toPx()), cornerRadius = CornerRadius(5.dp.toPx())) } } } } }
