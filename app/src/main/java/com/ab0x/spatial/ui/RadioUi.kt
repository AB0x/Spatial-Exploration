package com.ab0x.spatial.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.ab0x.spatial.core.Mode
import com.ab0x.spatial.device.*
import kotlin.math.*

private class Spot(val name: String, val hz: Double, val mode: Mode)
private val air = listOf(Spot("FM broadcast", 98.0e6, Mode.WFM), Spot("Amateur 2 m", 145.5e6, Mode.NFM), Spot("Remotes and sensors", 433.92e6, Mode.AM), Spot("Aircraft positions", 1090e6, Mode.AM))
private val ears = listOf(Spot("Mains hum", 120.0, Mode.USB), Spot("Voice", 300.0, Mode.USB), Spot("Partner chirps", 16500.0, Mode.USB), Spot("Movement tone", 18000.0, Mode.USB))

@Composable
fun RadioScreen(prefs: Prefs, start: Int, back: () -> Unit) {
    val c = LocalContext.current; val paint = Paint.PURPLE; var tab by remember { mutableIntStateOf(start) }; val e = remember { SdrEngine(c) }; WhileShown(start = {}, stop = { e.stop() })
    var src by remember { mutableStateOf(if (Demo.on) RadioSource.USB else if (Demo.rehearse) RadioSource.NETWORK else RadioSource.entries[prefs.num("sdrSource", 0.0).toInt().coerceIn(0, 2)]) }; var host by remember { mutableStateOf(if (Demo.rehearse) "10.0.2.2" else prefs.text("sdrHost", "192.168.1.10")) }; var port by remember { mutableIntStateOf(prefs.num("sdrPort", 1234.0).toInt()) }
    var ask by remember { mutableStateOf("") }; var missing by remember { mutableStateOf(false) }; val t by rememberTick(50); val fall = remember { Fall(360, 170) }; var peak by remember { mutableStateOf(FloatArray(0)) }; var auto by remember { mutableStateOf(true) }
    var lo by remember { mutableFloatStateOf(-110f) }; var hi by remember { mutableFloatStateOf(-30f) }; var vol by remember { mutableDoubleStateOf(prefs.num("sdrVol", 70.0)) }; SideEffect { e.volume = (vol / 100).toFloat() }
    LaunchedEffect(Demo.on) { if (Demo.on) { vol = 0.0; e.start(RadioSource.USB, "", 0, true) } else if (Demo.rehearse) { e.use(Mode.WFM); e.tune(98e6); e.start(RadioSource.NETWORK, host, port, false) } }
    LaunchedEffect(e.frames, t) { val s = e.spectrum; if (s.isNotEmpty() && e.running) { val sorted = s.copyOf().also { it.sort() }; val f = sorted[s.size / 4]; lo += (f - 6 - lo) * .08f; hi += (max(f + 45, sorted.last() + 4) - hi) * .08f; fall.add(s, lo + 4, hi); peak = if (peak.size != s.size) s.copyOf() else FloatArray(s.size) { max(s[it], peak[it] - .12f) } } }
    val drv = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> if (r.resultCode == Activity.RESULT_OK) e.start(RadioSource.USB, "127.0.0.1", 14423, false) else e.note = r.data?.getStringExtra("detailed_exception_message") ?: "The driver could not open a receiver. Is it plugged in?" }
    val wide = if (e.running) e.rate > 48000 else src != RadioSource.MIC; val mid = if (e.running && e.centre > 0) e.centre else e.tuned; val lowHz = if (wide) mid - 480e3 else 0.0; val spanHz = if (wide) 960e3 else 24000.0
    fun begin() { missing = false; e.note = ""; prefs.put("sdrSource", src.ordinal.toDouble()); when (src) { RadioSource.MIC -> e.start(src, "", 0, false); RadioSource.NETWORK -> e.start(src, host, port, false)
        RadioSource.USB -> try { drv.launch(Intent(Intent.ACTION_VIEW, Uri.parse("iqsrc://-a 127.0.0.1 -p 14423 -s 960000 -f ${max(24e6, e.tuned).toLong()}"))) } catch (x: ActivityNotFoundException) { missing = true } } }
    fun show(hz: Double) = if (hz >= 1e6) (hz / 1e6).f(3) to "MHz" else (hz / 1000).f(2) to "kHz"

    ToolFrame("Software radio", paint, back, listOf("Measure", "Live data", "How it works"), tab, { tab = it }) {
        if (tab == 2) { Lesson(Signals.radio, paint); return@ToolFrame }
        if (tab == 0) Pad(top = 14.dp) {
            Pick(listOf(RadioSource.MIC to "Microphone", RadioSource.USB to "USB receiver", RadioSource.NETWORK to "Over Wi-Fi"), src, paint) { if (it != src) { e.stop(); src = it; peak = FloatArray(0); if (it == RadioSource.MIC) { if (e.mode == Mode.WFM) e.use(Mode.USB); e.tune(1000.0) } else if (e.tuned < 24e6) { e.use(Mode.WFM); e.tune(98e6) } } }
            val (v, u) = show(e.tuned); Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.Bottom) { Reading(v, u, T.hero.copy(fontSize = T.hero.fontSize * .78f, lineHeight = T.hero.lineHeight * .78f), m = Modifier.weight(1f)); Txt(if (e.running) "${e.level.f(0)} dB" else "", T.mid, ink.dim, Modifier.padding(bottom = 11.dp)) }
            Tuned(e.spectrum, peak, lo, hi, lowHz, spanHz, e.tuned, e.mode, wide, Modifier.fillMaxWidth().padding(top = 6.dp).height(150.dp)) { e.tune(it) }
            FallView(fall, Modifier.fillMaxWidth().padding(top = 4.dp).height(150.dp)) { val x = ((e.tuned - lowHz) / spanHz).toFloat() * size.width; drawLine(Color(0xAAFFFFFF), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx()) }
            if (e.note.isNotEmpty()) Txt(e.note, T.body, m = Modifier.padding(top = 10.dp))
            if (missing) { Txt("A USB receiver needs the free SDR driver app, by the makers of the dongle software. Install it, plug the receiver in, and start again.", T.body, m = Modifier.padding(top = 10.dp)); Btn("Get the driver", m = Modifier.fillMaxWidth().padding(top = 8.dp)) { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=marto.rtl_tcp_andro"))) } } }
            Gate(if (src == RadioSource.MIC) Perms.mic else emptyList(), "The microphone is a radio receiver for sound: 0 to 24 kHz. Allow it to tune around in there.", paint) { Column {
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn(if (e.running) "Stop" else "Start", if (e.running) null else paint, Modifier.weight(1f)) { if (e.running) e.stop() else begin() }; Btn("Type a frequency", m = Modifier.weight(1f)) { ask = "freq" } } } }
            val step = if (!wide) 100.0 else if (e.mode == Mode.WFM) 100e3 else if (e.mode == Mode.USB || e.mode == Mode.LSB) 500.0 else 12.5e3
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn("− ${(step / 1000).f(if (step % 1000 == 0.0) 0 else 1)} kHz", m = Modifier.weight(1f)) { e.tune(e.tuned - step) }; Btn("+ ${(step / 1000).f(if (step % 1000 == 0.0) 0 else 1)} kHz", m = Modifier.weight(1f)) { e.tune(e.tuned + step) } }
            Head("How to decode"); Pick(Mode.entries.filter { wide || src != RadioSource.MIC || it != Mode.WFM }.map { it to it.title }, e.mode, paint) { e.use(it) }; Txt(e.mode.what + ".", T.small, ink.dim, Modifier.padding(top = 8.dp))
            Dial("Volume", vol, "%", 10.0, 0, 0.0, 100.0) { vol = it; prefs.put("sdrVol", it) }
            Head("Places to start"); (if (src == RadioSource.MIC && !Demo.on) ears else air).chunked(2).forEach { r -> Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { r.forEach { s -> Btn(s.name, m = Modifier.weight(1f)) { e.use(s.mode); e.tune(s.hz) } } } }
            if (src == RadioSource.NETWORK) { Head("Receiver address"); Txt("Run rtl_tcp on a computer with a receiver plugged in, on the same Wi-Fi. Start it with: rtl_tcp -a 0.0.0.0", T.small, ink.dim, Modifier.padding(bottom = 10.dp)); Btn("$host, port $port", m = Modifier.fillMaxWidth()) { ask = "host" } }
            if (src == RadioSource.MIC) Note("Use earphones, or the speaker may feed back into the microphone.", paint) else Note("Many countries limit what you may listen to. Broadcast stations are fine everywhere; check local rules for the rest.", paint)
        } else Pad {
            Params(listOf(Param("State", if (e.running) "Running" else "Stopped", e.note.ifEmpty { null }), Param("Receiver", e.tuner), Param("Tuned to", show(e.tuned).let { "${it.first} ${it.second}" }), Param("Middle of the band", if (wide) show(e.centre).let { "${it.first} ${it.second}" } else "–"), Param("Samples a second", "%,d".format(java.util.Locale.US, e.rate)), Param("Band seen at once", "${(spanHz / 1000).f(0)} kHz"), Param("Strength in channel", "${e.level.f(1)} dB", "0 dB is the most the converter can take"), Param("Noise floor", "${(lo + 6).f(0)} dB"), Param("Finest detail", "${(spanHz / max(1, e.spectrum.size)).f(0)} Hz"), Param("Channel width", "${(2 * e.mode.half / 1000).f(1)} kHz", e.mode.title), Param("Pieces processed", "${e.frames}"), Param("Pieces dropped", "${e.dropped}")))
            Head("Receiver settings"); Pick(listOf(-1 to "Auto gain", 100 to "10 dB", 280 to "28 dB", 496 to "49 dB"), e.gain ?: -1, paint) { e.gainTo(if (it < 0) null else it) }; Dial("Crystal correction", e.ppm.toDouble(), "ppm", 1.0, 0, -200.0, 200.0) { e.ppmTo(it.toInt()) }; Txt("Cheap receivers sit slightly off frequency. Tune to a station you know and correct until it is centred.", T.small, ink.dim)
        }
    }
    if (ask == "freq") Ask("Frequency", show(e.tuned).first, show(e.tuned).second, true, { ask = "" }) { s -> s.replace(',', '.').toDoubleOrNull()?.let { val m = if (wide || src != RadioSource.MIC) it * 1e6 else it * 1000; if (m in (if (src == RadioSource.MIC && !wide) 0.0..23900.0 else 24e6..1.766e9)) e.tune(m) }; ask = "" }
    if (ask == "host") Ask("Address and port", "$host:$port", onClose = { ask = "" }) { s -> val p = s.trim().split(':'); if (p[0].isNotBlank()) { host = p[0].trim(); port = p.getOrNull(1)?.trim()?.toIntOrNull()?.takeIf { it in 1..65535 } ?: 1234; prefs.set("sdrHost", host); prefs.put("sdrPort", port.toDouble()) }; ask = "" }
}

/** Live spectrum with the tuned channel marked. Touch or drag to tune. */
@Composable
private fun Tuned(s: FloatArray, peak: FloatArray, lo: Float, hi: Float, lowHz: Double, span: Double, tuned: Double, mode: Mode, wide: Boolean, m: Modifier, tune: (Double) -> Unit) {
    val k = ink; val c = Paint.PURPLE.color; val tm = rememberTextMeasurer(); val a by rememberUpdatedState(lowHz); val b by rememberUpdatedState(span); fun snap(x: Float, w: Int): Double { val f = a + b * (x / w).coerceIn(0f, 1f); val g = if (!wide) 50.0 else if (mode == Mode.WFM) 50e3 else 2.5e3; return (f / g).roundToLong() * g }
    Canvas(m.clip(RoundedCornerShape(6.dp)).background(k.slab).pointerInput(wide, mode) { detectTapGestures { tune(snap(it.x, size.width)) } }.pointerInput(wide, mode) { detectHorizontalDragGestures { ch, _ -> ch.consume(); tune(snap(ch.position.x, size.width)) } }) {
        val base = size.height - 20.dp.toPx(); fun x(f: Double) = ((f - lowHz) / span * size.width).toFloat()
        fun y(v: Float) = base - (base - 8.dp.toPx()) * ((v - lo) / (hi - lo)).coerceIn(0f, 1f)
        val f0 = tuned + when (mode) { Mode.USB -> 250.0; Mode.LSB -> -3050.0; else -> -mode.half }; val f1 = tuned + when (mode) { Mode.USB -> 3050.0; Mode.LSB -> -250.0; else -> mode.half }
        drawRect(c.copy(alpha = .22f), Offset(x(f0), 0f), Size(max(2.dp.toPx(), x(f1) - x(f0)), base)); drawLine(k.text, Offset(x(tuned), 0f), Offset(x(tuned), base), 1.5.dp.toPx())
        fun path(v: FloatArray) = Path().also { p -> val n = 360; for (i in 0 until n) { var t = -999f; for (q in i * v.size / n until max(i * v.size / n + 1, (i + 1) * v.size / n)) t = max(t, v[q]); val px = size.width * i / (n - 1); if (i == 0) p.moveTo(px, y(t)) else p.lineTo(px, y(t)) } }
        if (peak.size > 10) drawPath(path(peak), k.line, style = Stroke(1.2.dp.toPx())); if (s.size > 10) { val p = path(s); drawPath(p, c, style = Stroke(1.8.dp.toPx(), join = StrokeJoin.Round)); p.lineTo(size.width, base); p.lineTo(0f, base); p.close(); drawPath(p, c.copy(alpha = .16f)) }
        for (i in 1..4) { val f = lowHz + span * i / 5; val g = tm.measure(if (f >= 1e6) (f / 1e6).f(2) else (f / 1000).f(1), T.tick.copy(color = k.dim)); drawText(g, topLeft = Offset(x(f) - g.size.width / 2, base + 3.dp.toPx())) }
    }
}
