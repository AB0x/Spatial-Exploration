package com.ab0x.spatial.ui

import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ab0x.spatial.device.*
import java.util.Locale
import kotlin.math.*

private class Kind(val unit: String, val axes: List<String>, val what: String, val span: Float)
private fun kind(s: Sensor): Kind = when (s.type) {
    Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_ACCELEROMETER_UNCALIBRATED -> Kind("m/s²", listOf("X", "Y", "Z"), "A speck of silicon on springs. It feels gravity all the time, which is why a still phone reads 9.8 and not zero.", 4f)
    Sensor.TYPE_GRAVITY -> Kind("m/s²", listOf("X", "Y", "Z"), "The steady part of the accelerometer: which way is down.", 4f)
    Sensor.TYPE_LINEAR_ACCELERATION -> Kind("m/s²", listOf("X", "Y", "Z"), "The accelerometer with gravity taken away: only real movement is left.", 2f)
    Sensor.TYPE_GYROSCOPE, Sensor.TYPE_GYROSCOPE_UNCALIBRATED -> Kind("rad/s", listOf("X", "Y", "Z"), "A vibrating mass that is pushed sideways when the phone turns. It reports how fast, not how far.", .6f)
    Sensor.TYPE_MAGNETIC_FIELD, Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED -> Kind("µT", listOf("X", "Y", "Z"), "A film whose resistance changes with magnetic field. Finds north, and any steel that bends the Earth's field.", 12f)
    Sensor.TYPE_PRESSURE -> Kind("hPa", listOf("Pressure"), "A thin membrane over a sealed cavity. It bends with air pressure and can feel a single step on a staircase.", .3f)
    Sensor.TYPE_LIGHT -> Kind("lx", listOf("Light"), "A photodiode under the screen, used to set brightness.", 40f)
    Sensor.TYPE_PROXIMITY -> Kind("cm", listOf("Distance"), "Infrared light bounced off whatever is near the screen. Most phones only say near or far.", 5f)
    Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR -> Kind("", listOf("X", "Y", "Z", "W"), "Not a chip but a calculation: several sensors blended into one orientation.", 1f)
    else -> if (s.name.contains("temp", true) || s.stringType.contains("temp", true)) Kind("°C", listOf("Temperature"), "A thermometer inside another chip, there to correct that chip's drift. It feels the phone's warmth as much as the air.", 2f)
        else Kind("", listOf("1", "2", "3", "4", "5", "6"), "A maker-specific or event sensor. It may stay silent until something happens.", 1f)
}

private fun groupOf(s: Sensor) = when {
    s.name.contains("temp", true) || s.stringType.contains("temp", true) || s.type in listOf(Sensor.TYPE_PRESSURE, Sensor.TYPE_LIGHT, Sensor.TYPE_PROXIMITY, Sensor.TYPE_RELATIVE_HUMIDITY) -> "Surroundings"
    s.type in listOf(Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_ACCELEROMETER_UNCALIBRATED, Sensor.TYPE_GYROSCOPE, Sensor.TYPE_GYROSCOPE_UNCALIBRATED, Sensor.TYPE_LINEAR_ACCELERATION, Sensor.TYPE_GRAVITY) -> "Motion"
    s.type in listOf(Sensor.TYPE_MAGNETIC_FIELD, Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED, Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR, Sensor.TYPE_ORIENTATION) -> "Direction"
    else -> "Events and maker-specific"
}
private fun streams(s: Sensor) = s.reportingMode != Sensor.REPORTING_MODE_ONE_SHOT && s.reportingMode != Sensor.REPORTING_MODE_SPECIAL_TRIGGER

@Composable
fun SensorsScreen(start: Int, back: () -> Unit) {
    val c = LocalContext.current; val all = remember { Hub.all(c).distinctBy { it.name + it.type } }
    var open by remember { mutableStateOf(if (start == 1) all.firstOrNull { it.type == Sensor.TYPE_ACCELEROMETER } else null) }
    val o = open
    if (o != null) { SensorDetail(o) { open = null }; return }
    ToolFrame("Live sensors", Paint.YELLOW, back, scroll = false) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { Txt("${all.size} sensors on this phone. Touch one for its full feed.", T.small, ink.dim, Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) }
            for (g in listOf("Motion", "Direction", "Surroundings", "Events and maker-specific")) {
                val l = all.filter { groupOf(it) == g }; if (l.isEmpty()) continue
                item(g) { Txt(g, T.head, m = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 4.dp)) }
                items(l, { it.name + it.type }) { s -> SensorRow(s) { open = s } }
            }
        }
    }
}

@Composable
private fun SensorRow(s: Sensor, go: () -> Unit) {
    val st = if (streams(s)) rememberStream(s, periodUs = SensorManager.SENSOR_DELAY_UI) else null; val t by rememberTick(250); val k = kind(s)
    Row(Modifier.fillMaxWidth().clickable(onClick = go).padding(horizontal = 20.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) { Txt(s.name, T.body, lines = 1); Txt(s.vendor, T.tick, ink.dim) }
        val v = if (t >= 0 && st?.live == true) (0 until min(3, min(st.channels, k.axes.size))).joinToString("  ") { st.last(it).f(if (abs(st.last(it)) >= 1000) 0 else if (k.span < 1) 2 else 1) } + " " + k.unit else if (st == null) "event" else "–"
        Txt(v, T.data, if (st?.live == true) ink.text else ink.dim, lines = 1)
    }
}

@Composable
private fun SensorDetail(s: Sensor, back: () -> Unit) {
    BackHandler(onBack = back)
    val c = LocalContext.current; val st = rememberStream(s, periodUs = SensorManager.SENSOR_DELAY_FASTEST); val t by rememberTick(50); val k = kind(s); val cols = listOf(Paint.RED.color, Paint.GREEN.color, Paint.BLUE.color, Paint.YELLOW.color, Paint.PINK.color, Paint.ORANGE.color)
    var rec by remember { mutableStateOf<StringBuilder?>(null) }; var t0 by remember { mutableLongStateOf(0L) }; val lock = remember { Any() }
    DisposableEffect(st) { onDispose { st.tap = null } }
    ToolFrame(s.name, Paint.YELLOW, back) {
        Pad(top = 8.dp) {
            val n = if (t >= 0 && st.live) min(st.channels, k.axes.size) else 0
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), modifier = Modifier.heightIn(min = 66.dp)) { for (i in 0 until min(3, n)) Column { Txt(k.axes[i], T.tick, cols[i]); Reading(st.mean(i, 4).f(if (k.span < 1) 3 else 2), if (n == 1) k.unit else "", if (n == 1) T.big else T.mid) } }
            Graph((0 until n).map { Line(st.series(it, 400), if (n == 1) Paint.YELLOW.color else cols[it], k.axes[it]) }, k.unit, Modifier.fillMaxWidth().height(230.dp), k.span, if (k.span < 1) 2 else 1)
            Txt(k.what, T.body, m = Modifier.padding(top = 14.dp))
            val r = rec
            Btn(if (r == null) "Record to CSV" else "Stop and share", if (r == null) null else Paint.YELLOW, Modifier.fillMaxWidth().padding(top = 14.dp), st.live || r != null) {
                if (r == null) { val sb = StringBuilder("seconds," + (0 until max(1, st.channels)).joinToString(",") { k.axes.getOrElse(it) { i -> "v$i" } } + "\n"); t0 = 0; var first = 0L
                    st.tap = { ts, v -> synchronized(lock) { if (first == 0L) first = ts; if (sb.length < 20_000_000) sb.append(String.format(Locale.US, "%.6f", (ts - first) / 1e9)).append(',').append(v.joinToString(",")).append('\n') } }; rec = sb }
                else { st.tap = null; rec = null; val text = synchronized(lock) { r.toString() }; Captures.share(c, "${s.name.replace(Regex("[^A-Za-z0-9]+"), "_")}.csv", "text/csv", text.toByteArray()) }
            }
            Head("Parameters")
            Params((0 until n).map { Param("${k.axes[it]}, mean and 1 σ", "${st.mean(it, 200).f(3)}  ± ${st.sigma(it, 200).f(4)} ${k.unit}") } + listOf(
                Param("Rate now", "${st.rate().f(1)} Hz", "asking for the fastest"), Param("Timing jitter", "${st.jitterMs().f(3)} ms"), Param("Fastest the maker claims", if (s.minDelay > 0) "${1_000_000 / s.minDelay} Hz" else "on change"), Param("Resolution", "${String.format(Locale.US, "%.4g", s.resolution)} ${k.unit}"), Param("Range", "${String.format(Locale.US, "%.5g", s.maximumRange)} ${k.unit}"),
                Param("Power", "${s.power} mA"), Param("Maker", s.vendor), Param("Type", s.stringType.removePrefix("android.sensor.")), Param("Version", s.version.toString()), Param("Buffer", if (s.fifoMaxEventCount > 0) "${s.fifoMaxEventCount} events" else "none"), Param("Can wake the phone", if (s.isWakeUpSensor) "yes" else "no"),
                Param("Accuracy flag", listOf("unreliable", "low", "medium", "high").getOrElse(st.accuracy) { "not given" })))
        }
    }
}

@Composable
fun ReportScreen(back: () -> Unit) {
    val c = LocalContext.current; val g = remember { Report.build(c) }
    ToolFrame("Phone report", Paint.YELLOW, back) { Pad(top = 8.dp) {
        Txt("Everything this model tells an app about itself. Share it to have a new phone added, or to check whether its laser can be read more directly.", T.body)
        Btn("Share report", Paint.YELLOW, Modifier.fillMaxWidth().padding(top = 14.dp)) { Captures.share(c, "Phone_report.txt", "text/plain", Report.text(g).toByteArray()) }
        g.forEach { x -> Head(x.title); if (x.title == "Sensors") x.rows.forEach { Column(Modifier.padding(vertical = 6.dp)) { Txt(it.first, T.data); Txt(it.second, T.tick, ink.dim) } } else Params(x.rows.map { Param(it.first, it.second) }) }
    } }
}
