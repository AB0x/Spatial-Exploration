package com.ab0x.spatial.ui

import android.Manifest
import android.hardware.Sensor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.ab0x.spatial.core.*
import com.ab0x.spatial.device.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.*

@Composable
fun AltitudeScreen(prefs: Prefs, start: Int, back: () -> Unit) {
    val c = LocalContext.current; val scope = rememberCoroutineScope(); val paint = Paint.BLUE
    var tab by remember { mutableIntStateOf(start) }
    val baro = rememberStream(Sensor.TYPE_PRESSURE); val t by rememberTick(150)
    var gps by remember { mutableStateOf(prefs.num("gps", 0.0) > 0 && c.granted(Manifest.permission.ACCESS_FINE_LOCATION)) }
    val fix by rememberFix(gps); val fusion = remember { AltitudeFusion() }
    var qnh by remember { mutableDoubleStateOf(prefs.num("qnh", Air.ISA_HPA)) }
    var qnhFrom by remember { mutableStateOf(prefs.text("qnhFrom", "standard atmosphere")) }
    var zero by remember { mutableDoubleStateOf(Double.NaN) }; var msg by remember { mutableStateOf("") }; var askHeight by remember { mutableStateOf(false) }
    val trail = remember { ArrayList<Float>() }
    fun setQnh(v: Double, from: String) { qnh = v; qnhFrom = from; prefs.put("qnh", v); prefs.set("qnhFrom", from) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> gps = r[Manifest.permission.ACCESS_FINE_LOCATION] == true; prefs.put("gps", if (gps) 1.0 else 0.0); if (!gps) msg = "GPS needs precise location. The barometer keeps working without it." }

    val p = if (t >= 0) baro.mean(0, 25) else Double.NaN
    LaunchedEffect(baro) { while (true) { delay(250); if (baro.live) { trail += baro.mean(0, 6).toFloat(); if (trail.size > 240) trail.removeAt(0); if (zero.isNaN()) { delay(1500); zero = baro.mean(0, 25) } } } }
    LaunchedEffect(fix) { val f = fix; if (f != null && !p.isNaN()) fusion.gps(f.at / 1000.0, f.msl ?: f.ellipsoid, f.vAcc, Air.altitude(p, qnh)) }
    LaunchedEffect(gps, qnh) { fusion.reset() }
    val air = prefs.num("lastAir", 20.0)
    val isa = Air.altitude(p); val byBaro = Air.altitude(p, qnh)
    val fused = gps && fusion.ready
    val alt = if (fused) byBaro + fusion.bias else if (p.isNaN()) fix?.msl ?: fix?.ellipsoid ?: Double.NaN else byBaro
    val err = when { fused -> max(fusion.sigma, 2.0); qnhFrom == "standard atmosphere" -> 100.0; else -> 9.0 }
    val rel = if (zero.isNaN()) Double.NaN else Air.heightBetween(zero, p, air)

    ToolFrame("Altitude", paint, back, listOf("Measure", "Live data", "How it works"), tab, { tab = it }) {
        when (tab) {
            0 -> {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, top = 18.dp), verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Txt("Above sea level", T.small, ink.dim); Reading(alt.f(if (err > 20) 0 else 1), "m")
                        Txt("Within about ${err.f(0)} m. " + when { fused && fix?.msl == null -> "Satellite height, not converted to sea level on this Android version."; fused -> "Barometer steadied by GPS."; gps && fix == null -> "Waiting for satellites. Go near a window or outside."; else -> "Barometer only, using $qnhFrom." }, T.small, ink.dim, Modifier.padding(end = 8.dp))
                        Spacer(Modifier.height(22.dp)); Txt("Change since zero", T.small, ink.dim)
                        Reading((if (rel > .005) "+" else "") + rel.f(2), "m", T.big, paint.color)
                        Txt(if (abs(rel) < 1.2) "Climb a stair to see it move" else "About ${(abs(rel) / 3.5).f(1)} floors", T.small, ink.dim)
                        Btn("Zero here", m = Modifier.padding(top = 12.dp)) { zero = baro.mean(0, 25) }
                    }
                    Staff(rel, Modifier.width(132.dp).height(316.dp))
                }
                Pad {
                    SwitchRow("Use GPS", "Slow and rough on its own, but it corrects the barometer", gps, paint) { on -> msg = ""; if (on && !c.granted(Manifest.permission.ACCESS_FINE_LOCATION)) ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) else { gps = on; prefs.put("gps", if (on) 1.0 else 0.0) } }
                    Head("Sea-level pressure")
                    Txt("The barometer only knows pressure. Tell it today's pressure at sea level, or a height you are sure of, and it can give a true altitude without GPS.", T.small, ink.dim, Modifier.padding(bottom = 8.dp))
                    Dial("Sea level", qnh, "hPa", .25, 2, 900.0, 1090.0) { setQnh(it, "the pressure you set") }
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Btn("I know the height here", m = Modifier.weight(1f)) { askHeight = true }
                        Btn("Standard", m = Modifier.weight(.6f)) { setQnh(Air.ISA_HPA, "standard atmosphere") }
                    }
                    if (gps && fix != null) Btn("Get today's value online", m = Modifier.fillMaxWidth().padding(top = 10.dp)) { msg = "Asking open-meteo.com"; scope.launch { val w = fetchWeather(fix!!.lat, fix!!.lon); msg = if (w == null) "No answer. Check the connection." else { setQnh(w.qnh, "today's sea-level pressure"); "Set to ${w.qnh.f(1)} hPa. Outdoor air there is ${w.airC.f(1)} °C." } } }
                    if (msg.isNotEmpty()) Txt(msg, T.small, m = Modifier.padding(top = 10.dp))
                    if (gps && fix != null) Txt("Going online sends your position rounded to about 10 km.", T.small, ink.dim, Modifier.padding(top = 6.dp))
                }
            }
            1 -> Pad {
                Graph(listOf(Line(trail.toFloatArray(), paint.color, "Pressure")), "hPa", span = .3f, dec = 2, tail = "last minute")
                Spacer(Modifier.height(8.dp))
                Params(listOf(
                    Param("Pressure", "${p.f(3)} hPa"), Param("Noise, 1 σ", "${(baro.sigma(0, 60) * 100).f(1)} Pa", "about ${(baro.sigma(0, 60) * Air.metresPerHpa(p, air) * 100).f(0)} cm of height"),
                    Param("Sample rate", "${baro.rate().f(1)} Hz"), Param("Sea-level pressure in use", "${qnh.f(2)} hPa", qnhFrom), Param("Barometric altitude", "${byBaro.f(2)} m"),
                    Param("Standard-atmosphere altitude", "${isa.f(1)} m", "what an aircraft altimeter set to 1013.25 shows"), Param("Height per hPa here", "${Air.metresPerHpa(p, air).f(2)} m"),
                    Param("Air density", "${Air.density(p, air).f(3)} kg/m³", "at ${air.f(0)} °C"), Param("Water boils at", "${Air.boilingPoint(p).f(1)} °C"),
                    Param("GPS height, ellipsoid", fix?.let { "${it.ellipsoid.f(1)} m" } ?: "off or no fix"), Param("GPS height, sea level", fix?.msl?.let { "${it.f(1)} m" } ?: "–"),
                    Param("Geoid separation", fix?.msl?.let { "${(fix!!.ellipsoid - it).f(1)} m" } ?: "–", "gap between the GPS ellipsoid and mean sea level"),
                    Param("GPS accuracy", fix?.let { "± ${it.vAcc.f(1)} m up, ± ${it.hAcc.f(1)} m across" } ?: "–"), Param("Fused correction", if (fusion.ready) "${fusion.bias.f(1)} ± ${fusion.sigma.f(1)} m" else "–"),
                    Param("Position", fix?.let { "${it.lat.f(5)}, ${it.lon.f(5)}" } ?: "–")))
            }
            else -> Lesson(Lessons.altitude, paint)
        }
    }
    if (askHeight) Ask("Height above sea level here", "", "m", true, { askHeight = false }) { s -> s.replace(',', '.').toDoubleOrNull()?.let { if (!p.isNaN() && it in -450.0..9000.0) setQnh(Air.qnhFor(p, it), "the height you gave") }; askHeight = false }
}

/** A surveyor's levelling staff that slides past a pointer as you climb. */
@Composable
private fun Staff(rel: Double, m: Modifier) {
    val tm = rememberTextMeasurer(); val k = ink; val blue = Paint.BLUE.color; val red = Color(0xFFC8372B); val white = Color(0xFFF4F2EC); val black = Color(0xFF1B1E21)
    val show = remember { mutableDoubleStateOf(0.0) }; if (!rel.isNaN()) show.doubleValue += (rel - show.doubleValue) * .4
    Canvas(m.clipToBounds()) {
        val x0 = 34.dp.toPx(); val w = 62.dp.toPx(); val mid = size.height / 2; val met = 196.dp.toPx(); val cm = met / 100
        drawRect(white, Offset(x0, 0f), Size(w, size.height))
        val lo = floor(((show.doubleValue - mid / met) * 10)).toInt() - 1; val hi = ceil(((show.doubleValue + mid / met) * 10)).toInt() + 1
        for (d in lo..hi) {
            val y = (mid - (d / 10.0 - show.doubleValue) * met).toFloat(); val col = if (Math.floorMod(Math.floorDiv(d, 10), 2) == 0) black else red
            val left = Math.floorMod(d, 2) == 0; val bx = if (left) x0 else x0 + w / 2
            for (e in 0..2) drawRect(col, Offset(bx, y - cm * (1 + e * 2 + 1) + cm), Size(w / 2, cm)) // the three bars of an E
            drawRect(col, Offset(if (left) bx else bx + w / 2 - cm * 1.4f, y - cm * 5), Size(cm * 1.4f, cm * 5))
            val s = tm.measure(Math.floorMod(d, 10).toString(), T.strong.copy(color = col)); drawText(s, topLeft = Offset(if (left) x0 + w * .75f - s.size.width / 2 else x0 + w * .25f - s.size.width / 2, y - cm * 5 - s.size.height * .2f))
            if (Math.floorMod(d, 10) == 0) { val g = tm.measure("${d / 10}".replace('-', '−'), T.strong.copy(color = k.text)); drawText(g, topLeft = Offset(x0 + w + 9.dp.toPx(), y - g.size.height / 2)) }
        }
        drawLine(blue, Offset(6.dp.toPx(), mid), Offset(x0 + w, mid), 2.5.dp.toPx())
        drawPath(Path().apply { moveTo(4.dp.toPx(), mid - 9.dp.toPx()); lineTo(22.dp.toPx(), mid); lineTo(4.dp.toPx(), mid + 9.dp.toPx()); close() }, blue)
    }
}
