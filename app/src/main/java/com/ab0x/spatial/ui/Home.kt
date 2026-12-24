package com.ab0x.spatial.ui

import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.ab0x.spatial.BuildConfig
import com.ab0x.spatial.core.Air
import com.ab0x.spatial.device.*
import kotlin.math.*

enum class Screen(val title: String, val paint: Paint, val does: String, val uses: String) {
    HOME("", Paint.PINK, "", ""),
    DISTANCE("Distance", Paint.PINK, "How far away is it, by laser-aided focus and depth", "Laser focus, camera, motion"),
    MAP("Point map", Paint.PINK, "Walk around and mark points to build up a room or object", "Depth, motion"),
    ALTITUDE("Altitude", Paint.BLUE, "Height above sea level and floor to floor, with or without GPS", "Barometer, GPS"),
    TEMPERATURE("Air temperature", Paint.ORANGE, "Estimated from thermometers inside the phone", "Barometer chip, motion chip, battery"),
    METAL("Metal finder", Paint.RED, "Steel in walls: where it is and roughly how deep", "Magnetometer, gyroscope"),
    WIRE("Live wire", Paint.RED, "Hum from wires carrying current, with amps and watts", "Magnetometer at full speed"),
    MATERIAL("Material", Paint.RED, "Knock on it and compare with samples you have taught", "Microphone, magnetometer"),
    PARTNER("Find a partner", Paint.PURPLE, "Points to another phone running this app: left or right, and how many metres", "Bluetooth, Wi-Fi, sound, compass"),
    MOVEMENT("Movement", Paint.PURPLE, "Notices a person moving, by sound echo or ripples in Bluetooth", "Speaker, microphone, Bluetooth"),
    WALL("Behind the wall", Paint.PURPLE, "Maps what blocks radio and what bends the magnetic field, cell by cell", "Bluetooth, Wi-Fi, magnetometer"),
    SPECTRUM("Spectrum", Paint.PURPLE, "Every transmitter this phone can hear now, by frequency", "Wi-Fi, Bluetooth, cellular, satellites, microphone"),
    RADIO("Software radio", Paint.PURPLE, "Tune in, see and listen, from the microphone or a USB receiver", "Microphone, USB port"),
    RADIOS("Radios in this phone", Paint.PURPLE, "Each communication part, its frequency and what it can do", "All"),
    DRAW("Air drawing", Paint.GREEN, "Hold the phone like a pen and draw in space", "Camera, motion"),
    CAPTURES("My captures", Paint.GREEN, "View, clean up, measure and export", ""),
    SENSORS("Live sensors", Paint.YELLOW, "Every sensor in this phone, streaming", "All"),
    REPORT("Phone report", Paint.YELLOW, "What this model offers, to share or compare", ""),
}

@Composable
fun Home(go: (Screen) -> Unit) = Column(Modifier.fillMaxSize().background(ink.ground).verticalScroll(rememberScrollState()).windowInsetsPadding(WindowInsets.safeDrawing)) {
    val c = LocalContext.current
    val rot = rememberStream(Sensor.TYPE_ROTATION_VECTOR); val mag = rememberStream(Sensor.TYPE_MAGNETIC_FIELD)
    val baro = rememberStream(Sensor.TYPE_PRESSURE); val light = rememberStream(Sensor.TYPE_LIGHT)
    val prefs = remember { Prefs(c) }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt("Spatial Exploration", T.title, m = Modifier.weight(1f)); if (Demo.on) DemoTag()
    }
    SiteMarker(rot, mag, baro, light)

    @Composable fun group(name: String, items: List<Screen>) {
        Txt(name, T.head, m = Modifier.padding(start = 20.dp, top = 26.dp, bottom = 6.dp))
        items.forEach { s -> ToolRow(s, when (s) {
            Screen.ALTITUDE -> { { if (baro.live) "${Air.altitude(baro.mean(0, 20), prefs.num("qnh", Air.ISA_HPA)).f(0)} m" else "" } }
            Screen.METAL -> { { if (mag.live) "${len(mag).f(0)} µT" else "" } }
            Screen.CAPTURES -> { { Captures.list(c).size.toString() } }
            Screen.SENSORS -> { { Hub.all(c).size.toString() } }
            else -> { { "" } }
        }) { go(s) } }
    }
    group("Measure", listOf(Screen.DISTANCE, Screen.ALTITUDE, Screen.TEMPERATURE))
    group("Find", listOf(Screen.METAL, Screen.WIRE, Screen.MATERIAL))
    group("Signals", listOf(Screen.PARTNER, Screen.MOVEMENT, Screen.WALL, Screen.SPECTRUM, Screen.RADIO, Screen.RADIOS))
    group("Make", listOf(Screen.MAP, Screen.DRAW, Screen.CAPTURES))
    group("Look inside", listOf(Screen.SENSORS, Screen.REPORT))
    Pad(top = 26.dp) {
        SwitchRow("Demo data", "Invented readings, for trying tools this phone lacks sensors for", Demo.on, Paint.YELLOW) { Demo.on = it }
        Txt("The colours follow the paint surveyors use to mark the ground: pink for survey points, red for electrical, and so on.", T.small, ink.dim, Modifier.padding(top = 14.dp))
        Txt("Version ${BuildConfig.VERSION_NAME}", T.small, ink.dim, Modifier.padding(top = 10.dp, bottom = 28.dp))
    }
}

private fun len(s: Stream) = sqrt((0..2).sumOf { s.mean(it, 10).pow(2) })

@Composable
private fun ToolRow(s: Screen, live: () -> String, go: () -> Unit) {
    val t by rememberTick(500)
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = go).padding(start = 20.dp, end = 20.dp, top = 11.dp, bottom = 11.dp).height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        PaintMark(s.paint.color, Modifier.padding(vertical = 4.dp).width(7.dp).fillMaxHeight())
        Column(Modifier.weight(1f).padding(start = 16.dp, end = 12.dp)) { Txt(s.title, T.strong.copy(fontSize = T.head.fontSize * .82f)); Txt(s.does, T.small, ink.dim) }
        val v = remember(t) { live() }
        Txt(v, T.mid, ink.text, lines = 1)
    }
}

/** The survey mark, alive: the ring is a compass, the inner dot a spirit level. */
@Composable
private fun SiteMarker(rot: Stream, mag: Stream, baro: Stream, light: Stream) {
    val t by rememberTick(33); val tm = rememberTextMeasurer(); val k = ink; val pink = Paint.PINK.color
    val r = remember { FloatArray(9) }; val o = remember { FloatArray(3) }
    val live = t >= 0 && rot.live
    if (live) { SensorManager.getRotationMatrixFromVector(r, FloatArray(min(4, max(3, rot.channels))) { rot.last(it) }); SensorManager.getOrientation(r, o) }
    val head = (Math.toDegrees(o[0].toDouble()) + 360) % 360
    val tilt = if (live) Math.toDegrees(acos(r[8].toDouble().coerceIn(-1.0, 1.0))) else Double.NaN
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(208.dp)) {
            val m = Offset(size.width / 2, size.height / 2); val rad = size.width / 2 - 24.dp.toPx()
            for (a in 0 until 360 step 6) {
                val th = Math.toRadians(a - head - 90); val d = Offset(cos(th).toFloat(), sin(th).toFloat()); val big = a % 30 == 0
                drawLine(if (big) k.text else k.line, m + d * rad, m + d * (rad - (if (big) 11 else 6).dp.toPx()), (if (big) 2 else 1.4f).toFloat().dp.toPx(), StrokeCap.Round)
            }
            listOf("N", "E", "S", "W").forEachIndexed { i, s ->
                val th = Math.toRadians(i * 90 - head - 90); val g = tm.measure(s, T.strong.copy(color = if (i == 0) pink else k.dim))
                drawText(g, topLeft = m + Offset(cos(th).toFloat(), sin(th).toFloat()) * (rad + 13.dp.toPx()) - Offset(g.size.width / 2f, g.size.height / 2f))
            }
            val ir = rad * .5f
            target(pink, m, ir, 5.dp.toPx(), .5f, 1.42f)
            if (live) { val b = Offset(-r[6], r[7]) * (ir * 1.6f); val l = b.getDistance(); val q = if (l > ir) b * (ir / l) else b; drawCircle(k.ground, 9.dp.toPx(), m + q); drawCircle(k.text, 6.5.dp.toPx(), m + q); drawCircle(k.ground, 9.dp.toPx(), m + q, style = Stroke(1f)) }
        }
        Column(Modifier.weight(1f).padding(start = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable fun one(n: String, v: String, u: String) = Column { Txt(n, T.tick, ink.dim); Reading(v, u, T.mid) }
            one("Heading, magnetic", if (live) (head.roundToInt() % 360).toString() else "–", "°"); one("Tilt from level", tilt.f(1), "°")
            one("Pressure", baro.mean(0, 25).f(2), "hPa"); one("Light", light.last().f(0), "lx")
        }
    }
}
