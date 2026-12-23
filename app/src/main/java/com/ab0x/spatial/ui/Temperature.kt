package com.ab0x.spatial.ui

import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.os.BatteryManager
import android.os.PowerManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ab0x.spatial.core.ThermalModel
import com.ab0x.spatial.device.*
import kotlinx.coroutines.delay
import kotlin.math.*

@Composable
fun TemperatureScreen(prefs: Prefs, start: Int, back: () -> Unit) {
    val c = LocalContext.current; val paint = Paint.ORANGE
    var tab by remember { mutableIntStateOf(start) }
    val t by rememberTick(400)
    val chips = remember(Demo.on) { if (Demo.on) listOf(null to "Barometer chip", null to "Motion chip") else Hub.chipThermometers(c).map { it to it.name } }
    val streams = chips.mapIndexed { i, (s, n) -> key(n, i) { n to rememberStream(s, if (i == 0) Demo.TEMP else Demo.TEMP2) } }
    val direct = rememberStream(Hub.manager(c).getDefaultSensor(Sensor.TYPE_AMBIENT_TEMPERATURE), -103)
    val now0 = if (t >= 0) direct.mean(0, 5) else Double.NaN; val hasDirect = !Demo.on && now0 in -60.0..90.0 && now0 != 0.0
    var batt by remember { mutableDoubleStateOf(Double.NaN) }; var power by remember { mutableDoubleStateOf(Double.NaN) }; var charging by remember { mutableStateOf(false) }
    val model = remember { ThermalModel() }; var refs by remember { mutableStateOf(prefs.heat) }; var trim by remember { mutableDoubleStateOf(prefs.num("tempTrim", 0.0)) }
    remember(refs) { model.calibrate(refs) }
    val hist = remember { ArrayList<DoubleArray>() }; var ask by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) {
        val i = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)); batt = if (Demo.on) 33.4 else (i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10.0
        charging = (i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val bm = c.getSystemService(BatteryManager::class.java); power = abs(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) / 1e6 * (i?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0) / 1000.0); delay(2000) } }
    val temps = if (t >= 0) streams.map { (n, s) -> n to s.mean(0, 8) } else emptyList()
    val ok = temps.filter { it.second in -60.0..90.0 }
    val edge = ok.minOfOrNull { it.second } ?: batt; val core = max(ok.maxOfOrNull { it.second } ?: batt, if (batt.isNaN()) -99.0 else batt)
    val est = if (hasDirect) now0 + trim else model.air(edge, core) + trim
    val now = rememberUpdatedState(doubleArrayOf(est, edge, core))
    LaunchedEffect(Demo.on) { hist.clear(); delay(1200); while (true) { if (!now.value[0].isNaN()) { hist += now.value; if (hist.size > 600) hist.removeAt(0); if (!Demo.on) prefs.put("lastAir", now.value[0]) }; delay(2000) } }
    val slope = hist.takeLast(31).let { h -> if (h.size < 10) Double.NaN else (h.last()[1] - h.first()[1]) / ((h.size - 1) * 2 / 60.0) }
    val heading = hist.size.let { n -> if (n < 61) null else ThermalModel.settle(hist[n - 61][1], hist[n - 31][1], hist[n - 1][1]) }
    val settled = !slope.isNaN() && abs(slope) < .15
    val err = when { hasDirect -> 1.0; ok.isEmpty() -> 6.0; refs.isEmpty() && trim == 0.0 -> 4.0; !settled -> 2.5; refs.size > 1 -> 1.0; else -> 1.5 }

    ToolFrame("Air temperature", paint, back, listOf("Measure", "Live data", "How it works"), tab, { tab = it }) {
        when (tab) {
            0 -> {
                Pad {
                    Txt(if (hasDirect) "Air, measured" else "Air, estimated", T.small, ink.dim); Reading(est.f(1), "°C")
                    Txt("Within about ${err.f(0)} °C. " + when { charging -> "Unplug it: charging heats the phone."; slope.isNaN() -> "Watching whether the phone is warming or cooling."; settled -> "The phone has settled."; slope > 0 -> "The phone is warming by ${slope.f(1)} °C a minute. Wait for it to settle."; else -> "The phone is cooling by ${(-slope).f(1)} °C a minute. Wait for it to settle." }, T.small, ink.dim)
                    Spacer(Modifier.height(20.dp)); HeatBars(ok + ("Battery" to batt), est)
                    Head("Calibrate")
                    Txt("Leave the phone lying idle beside a real thermometer for ten minutes, then type what it says. One reading corrects the offset. A second, with the phone warmer or cooler, also teaches it how fast heat leaks out.", T.small, ink.dim, Modifier.padding(bottom = 10.dp))
                    Dial("Offset", trim, "°C", .1, 1, -20.0, 20.0) { trim = it; prefs.put("tempTrim", it) }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Btn("Enter true temperature", paint, Modifier.weight(1f), !Demo.on) { ask = true }
                        if (refs.isNotEmpty() || trim != 0.0) Btn("Reset", m = Modifier.weight(.5f)) { refs = emptyList(); prefs.heat = refs; trim = 0.0; prefs.put("tempTrim", 0.0) }
                    }
                    Txt(if (refs.isEmpty()) "Not calibrated yet." else "${refs.size} reference reading${if (refs.size > 1) "s" else ""} stored.", T.small, ink.dim, Modifier.padding(top = 10.dp))
                    if (ok.isEmpty() && !hasDirect) Note("This phone keeps its chip thermometers to itself, so only the battery is used. Expect a rougher answer.", paint)
                }
            }
            1 -> Pad {
                val h = hist.toList(); fun s(i: Int) = FloatArray(h.size) { h[it][i].toFloat() }
                Graph(listOf(Line(s(2), Paint.RED.color, "Warmest part"), Line(s(1), paint.color, "Coolest part"), Line(s(0), Paint.BLUE.color, "Air")), "°C", Modifier.fillMaxWidth().height(210.dp), 3f, tail = "last ${(h.size * 2 / 60.0).f(0)} min")
                Spacer(Modifier.height(8.dp))
                Params(temps.map { (n, v) -> Param(n, "${v.f(2)} °C") } + listOf(
                    Param("Battery", "${batt.f(1)} °C"), Param("Power drawn", "${power.f(2)} W", if (charging) "charging" else "on battery"), Param("Coolest part, edge", "${edge.f(2)} °C"), Param("Warmest part, core", "${core.f(2)} °C"),
                    Param("Heat leak factor β", model.beta.f(3), "air = edge − β × (core − edge) + offset"), Param("Offset", "${(model.offset + trim).f(2)} °C"), Param("Drift", "${slope.f(2)} °C/min"),
                    Param("Edge is heading for", heading?.let { "${it.f(1)} °C" } ?: "–", "fitted to the cooling curve over 2 min"), Param("Thermal status", listOf("none", "light", "moderate", "severe", "critical", "emergency", "shutdown").getOrElse(c.getSystemService(PowerManager::class.java).currentThermalStatus) { "?" })))
            }
            else -> Lesson(Lessons.temperature, paint)
        }
    }
    if (ask) Ask("What does the thermometer say?", "", "°C", true, { ask = false }) { s -> s.replace(',', '.').toDoubleOrNull()?.let { v -> if (v in -40.0..70.0) { refs = (refs + ThermalModel.Ref(edge, core, v)).takeLast(6); prefs.heat = refs; trim = 0.0; prefs.put("tempTrim", 0.0) } }; ask = false }
}

/** Every thermometer on one scale, from the hot core out to the air. */
@Composable
private fun HeatBars(list: List<Pair<String, Double>>, air: Double) {
    val k = ink; val hot = Paint.ORANGE.color; val cool = Paint.BLUE.color
    val all = (list.sortedByDescending { it.second } + ("Air" to air)).filter { !it.second.isNaN() }; if (all.isEmpty()) return
    val lo = floor((all.minOf { it.second } - 2) / 5) * 5; val hi = ceil((all.maxOf { it.second } + 1) / 5) * 5
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { all.forEach { (n, v) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Txt(n, T.small, if (n == "Air") ink.text else ink.dim, Modifier.width(118.dp), 1)
            Canvas(Modifier.weight(1f).height(12.dp)) { val r = CornerRadius(3.dp.toPx()); drawRoundRect(k.slab, cornerRadius = r); drawRoundRect(if (n == "Air") cool else hot, size = Size(size.width * ((v - lo) / (hi - lo)).toFloat().coerceIn(0f, 1f), size.height), cornerRadius = r) }
            Txt(v.f(1), T.data, m = Modifier.width(48.dp).padding(start = 10.dp))
        } } }
}
