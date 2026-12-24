package com.ab0x.spatial.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlin.math.*

class LessonText(val art: Art, val idea: String, val steps: List<String>, val science: List<Pair<String, String>>, val formulas: List<Pair<String, String>>, val limits: List<String>)
enum class Art { PULSE, AIR, HEAT, FIELD, WIRE, KNOCK, MAP, PEN, DIAL, ECHO, BEAM, SHADOW, MIXER }

@Composable
fun Lesson(l: LessonText, paint: Paint) = Pad {
    Txt(l.idea, T.body.copy(fontSize = T.body.fontSize * 1.12f, lineHeight = T.body.lineHeight * 1.12f)); Picture(l.art, paint.color)
    Head("How to"); l.steps.forEachIndexed { i, s -> Row(Modifier.padding(vertical = 5.dp)) { Txt("${i + 1}", T.mid, paint.color, Modifier.width(32.dp)); Txt(s, T.body) } }
    Head("The science"); l.science.forEach { (a, b) -> Txt(a, T.strong, m = Modifier.padding(top = 6.dp)); Txt(b, T.body, m = Modifier.padding(bottom = 8.dp)) }
    if (l.formulas.isNotEmpty()) { Head("The sums"); l.formulas.forEach { (a, b) -> Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(6.dp)).background(ink.slab).padding(14.dp)) { Txt(a, T.mid.copy(fontSize = T.head.fontSize)); Txt(b, T.small, ink.dim, Modifier.padding(top = 4.dp)) } } }
    Head("Where it goes wrong"); l.limits.forEach { Row(Modifier.padding(vertical = 5.dp).height(IntrinsicSize.Min)) { PaintMark(paint.color, Modifier.padding(top = 10.dp).size(12.dp, 4.dp)); Txt(it, T.body, m = Modifier.padding(start = 14.dp)) } }
}

@Composable
private fun Picture(a: Art, c: Color) {
    val t by rememberInfiniteTransition(label = "art").animateFloat(0f, 1f, infiniteRepeatable(tween(if (a == Art.PULSE) 2600 else 5200, easing = LinearEasing)), label = "t"); val k = ink; val tm = rememberTextMeasurer()
    Canvas(Modifier.fillMaxWidth().padding(top = 18.dp).height(190.dp).clip(RoundedCornerShape(8.dp)).background(k.slab)) { when (a) { Art.PULSE -> pulse(t, c, k, tm); Art.AIR -> air(t, c, k, tm); Art.HEAT -> heat(t, c, k, tm); Art.FIELD -> field(t, c, k, tm); Art.WIRE -> wire(t, c, k, tm); Art.KNOCK -> knock(t, c, k, tm); Art.MAP -> map(t, c, k, tm); Art.PEN -> pen(t, c, k, tm); Art.DIAL -> dial(t, c, k, tm); Art.ECHO -> echo(t, c, k, tm); Art.BEAM -> beam(t, c, k, tm); Art.SHADOW -> shadow(t, c, k, tm); Art.MIXER -> mixer(t, c, k, tm) } }
}

internal fun DrawScope.word(tm: TextMeasurer, s: String, x: Float, y: Float, c: Color, mid: Boolean = false) { val g = tm.measure(s, T.tick.copy(color = c)); drawText(g, topLeft = Offset(if (mid) x - g.size.width / 2 else x, y)) }
internal fun DrawScope.phone(x: Float, y: Float, w: Float, h: Float, k: Ink) { drawRoundRect(k.raised, Offset(x, y), Size(w, h), CornerRadius(w * .16f)); drawRoundRect(k.text, Offset(x, y), Size(w, h), CornerRadius(w * .16f), style = Stroke(2.dp.toPx())) }

private fun DrawScope.pulse(t: Float, c: Color, k: Ink, tm: TextMeasurer) {
    val y = size.height * .42f; val x0 = 62.dp.toPx(); val x1 = size.width - 46.dp.toPx(); phone(34.dp.toPx(), y - 46.dp.toPx(), 18.dp.toPx(), 92.dp.toPx(), k); drawRect(k.line, Offset(x1, 18.dp.toPx()), Size(14.dp.toPx(), size.height * .62f))
    val back = t > .5f; val q = if (back) 1 - (t - .5f) * 2 else t * 2; val x = x0 + (x1 - x0) * q
    drawLine(c.copy(alpha = .3f), Offset(x0, y), Offset(x1, y), 1.5.dp.toPx()); for (i in 0..5) { val xx = x + (if (back) 1 else -1) * i * 7.dp.toPx(); if (xx in x0..x1) drawCircle(c.copy(alpha = (if (back) .6f else 1f) * (1 - i / 6f)), (5 - i * .6f).dp.toPx(), Offset(xx, y)) }
    word(tm, "Out and back, 1 m each way: 6.7 billionths of a second", size.width / 2, size.height - 32.dp.toPx(), k.text, true)
}
private fun DrawScope.air(t: Float, c: Color, k: Ink, tm: TextMeasurer) {
    val r = java.util.Random(8); val w = size.width * .62f; repeat(230) { val h = (-ln(1 - r.nextDouble() * .93) / 2.7).toFloat(); val x = r.nextFloat() * w + 3 * sin(t * 6.28f + it); drawCircle(c.copy(alpha = .75f), 1.9.dp.toPx(), Offset(x + 10.dp.toPx(), size.height * (.97f - h * .95f))) }
    val q = (.5f - .5f * cos(t * 6.283f)); val y = size.height * (.86f - .66f * q); phone(w * .5f, y - 13.dp.toPx(), 15.dp.toPx(), 26.dp.toPx(), k)
    val x = size.width * .72f; val p = 1013 * exp(-q * .115); word(tm, "Pressure", x, y - 30.dp.toPx(), k.dim); drawText(tm.measure("${p.roundToInt()} hPa", T.mid.copy(color = k.text)), topLeft = Offset(x, y - 16.dp.toPx())); word(tm, "${(q * 9.7f).roundToInt() * 100} m", x, y + 16.dp.toPx(), c)
}
private fun DrawScope.heat(t: Float, c: Color, k: Ink, tm: TextMeasurer) {
    val o = Offset(size.width / 2, size.height * .46f); phone(o.x - 42.dp.toPx(), o.y - 68.dp.toPx(), 84.dp.toPx(), 136.dp.toPx(), k); drawRoundRect(c, o - Offset(17.dp.toPx(), 22.dp.toPx()), Size(34.dp.toPx(), 44.dp.toPx()), CornerRadius(5.dp.toPx()))
    for (i in 0 until 16) { val a = i * .3927f + .2f; val d = Offset(cos(a), sin(a)); for (j in 0..2) { val q = (t * 2 + j / 3f + i * .13f) % 1f; drawCircle(c.copy(alpha = (1 - q) * .9f), 2.4.dp.toPx(), o + d * ((26 + 92 * q).dp.toPx())) } }
    word(tm, "Core", o.x, o.y - 7.dp.toPx(), Color(0xFF14171A), true); word(tm, "Edge chips", o.x - 128.dp.toPx(), 14.dp.toPx(), k.dim); drawLine(k.dim, Offset(o.x - 66.dp.toPx(), 24.dp.toPx()), Offset(o.x - 34.dp.toPx(), 40.dp.toPx()), 1.dp.toPx()); word(tm, "Air", o.x + 116.dp.toPx(), o.y - 6.dp.toPx(), k.text)
}
private fun DrawScope.field(t: Float, c: Color, k: Ink, tm: TextMeasurer) {
    val o = Offset(size.width / 2, size.height * .62f); val rr = 20.dp.toPx()
    for (i in 0..11) { val y0 = size.height * (i + .5f) / 12; val p = Path(); for (s in 0..60) { val x = size.width * s / 60; val dx = (x - o.x) / (rr * 3.4f); val dy = y0 - o.y; val y = y0 - dy * .74f * exp(-dx * dx) * exp(-abs(dy) / (rr * 4)); if (s == 0) p.moveTo(x, y) else p.lineTo(x, y) }; drawPath(p, k.line, style = Stroke(1.5.dp.toPx())) }
    drawCircle(c, rr, o); word(tm, "Steel", o.x, o.y - 7.dp.toPx(), Color(0xFF14171A), true)
    val x = size.width * (.08f + .84f * (.5f - .5f * cos(t * 6.283f))); val s = exp(-((x - o.x) / (rr * 3)).pow(2)); phone(x - 26.dp.toPx(), 22.dp.toPx(), 52.dp.toPx(), 14.dp.toPx(), k); drawRect(c, Offset(x - 3.dp.toPx(), (54 - 0).dp.toPx() - 0), Size(6.dp.toPx(), (3 + 22 * s).dp.toPx())); word(tm, "Earth's field", 10.dp.toPx(), size.height - 22.dp.toPx(), k.dim)
}
private fun DrawScope.wire(t: Float, c: Color, k: Ink, tm: TextMeasurer) {
    val o = Offset(size.width * .27f, size.height * .47f); val a = sin(t * 6.283f * 3); for (i in 1..5) drawCircle(c.copy(alpha = abs(a) * (1 - i / 6.5f)), (i * 13 + 8).dp.toPx(), o, style = Stroke(2.2.dp.toPx())); drawCircle(Color(0xFFC77B3B), 9.dp.toPx(), o); word(tm, "Current swings back and forth", o.x, size.height - 24.dp.toPx(), k.dim, true)
    val x0 = size.width * .56f; val w = size.width * .4f; val m = size.height * .47f; val h = 44.dp.toPx(); val p = Path(); for (s in 0..160) { val x = x0 + w * s / 160; val y = m - h * sin(s / 160f * 6.283f * 6 ); if (s == 0) p.moveTo(x, y) else p.lineTo(x, y) }; drawPath(p, k.line, style = Stroke(1.5.dp.toPx()))
    val f = Path(); for (s in 0..10) { val x = x0 + w * s / 10; val y = m - h * sin(s / 10f * 6.283f * 6); if (s == 0) f.moveTo(x, y) else f.lineTo(x, y) }; drawPath(f, c, style = Stroke(2.dp.toPx())); for (s in 0..10) drawCircle(c, 3.5.dp.toPx(), Offset(x0 + w * s / 10, m - h * sin(s / 10f * 6.283f * 6))); word(tm, "Samples trace a slower wave", x0 + w / 2, size.height - 24.dp.toPx(), k.dim, true)
}
private fun DrawScope.knock(t: Float, c: Color, k: Ink, tm: TextMeasurer) {
    listOf(Triple("Steel", 46f, 2.2f), Triple("Wood", 20f, 8f), Triple("Gypsum", 9f, 6f)).forEachIndexed { i, (n, f, d) -> val y = size.height * (.2f + .3f * i); word(tm, n, 16.dp.toPx(), y - 8.dp.toPx(), k.text); val x0 = 82.dp.toPx(); val w = size.width - x0 - 14.dp.toPx(); val p = Path(); val seen = (t * 1.6f).coerceAtMost(1f); for (s in 0..(260 * seen).toInt()) { val u = s / 260f; val v = y - 22.dp.toPx() * exp(-u * d) * sin(u * 6.283f * f); if (s == 0) p.moveTo(x0, y) else p.lineTo(x0 + w * u, v) }; drawPath(p, c, style = Stroke(1.8.dp.toPx())) }
}
private fun DrawScope.map(t: Float, c: Color, k: Ink, tm: TextMeasurer) {
    val l = 40.dp.toPx(); val r = size.width - 40.dp.toPx(); val top = 26.dp.toPx(); val b = size.height - 34.dp.toPx(); drawLine(k.line, Offset(l, top), Offset(r, top), 3.dp.toPx()); drawLine(k.line, Offset(l, top), Offset(l, b), 3.dp.toPx()); drawLine(k.line, Offset(r, top), Offset(r, b), 3.dp.toPx())
    val n = 26; val now = (t * (n + 6)).toInt(); val at = { i: Int -> val u = i / (n - 1f) * 3; when { u < 1 -> Offset(l, b + (top - b) * u); u < 2 -> Offset(l + (r - l) * (u - 1), top); else -> Offset(r, top + (b - top) * (u - 2)) } }
    val me = Offset(size.width * (.35f + .3f * t), b - 24.dp.toPx() - 10.dp.toPx() * sin(t * 6.28f)); for (i in 0 until min(n, now)) drawCircle(c, 4.dp.toPx(), at(i)); if (now < n) drawLine(c.copy(alpha = .55f), me, at(now), 1.5.dp.toPx()); phone(me.x - 7.dp.toPx(), me.y - 12.dp.toPx(), 14.dp.toPx(), 24.dp.toPx(), k); word(tm, "Known position + known distance = a point in the room", size.width / 2, size.height - 24.dp.toPx(), k.text, true)
}
private fun DrawScope.pen(t: Float, c: Color, k: Ink, tm: TextMeasurer) {
    val f = { u: Float -> Offset(size.width * (.5f + .36f * sin(u * 6.283f)), size.height * (.44f + .3f * sin(u * 12.566f))) }; val p = Path(); val n = (t * 1.15f).coerceAtMost(1f); for (s in 0..(200 * n).toInt()) { val o = f(s / 200f); if (s == 0) p.moveTo(o.x, o.y) else p.lineTo(o.x, o.y) }; drawPath(p, c, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)); val o = f(n); phone(o.x - 10.dp.toPx(), o.y, 20.dp.toPx(), 38.dp.toPx(), k); word(tm, "The path of the phone becomes the line", size.width / 2, size.height - 22.dp.toPx(), k.dim, true)
}

object Lessons {
    val distance = LessonText(Art.PULSE, "A laser beside the camera fires invisible flashes and times the echo. The phone uses that to focus, and does not hand the raw time to apps. So this tool reads what the laser causes, where the lens settles, and checks it against two other methods.",
        listOf("Aim the pink target at a surface.", "Move the phone gently from side to side for a second or two.", "Wait for the ± figure to stop shrinking, then touch Hold.", "Under half a metre, trust the focus figure most. Beyond a metre, trust depth and surface."),
        listOf("Laser-aided focus" to "To focus on something near, the lens moves out. Its position is reported in dioptres, which is simply one divided by the distance in metres. In dim light or against a plain wall the laser does most of the work. In bright, detailed scenes the camera's own focus pixels help.", "Depth from motion" to "Shift your head and near things move more than far ones. Knowing exactly how the phone moved, that shift gives a distance for thousands of spots at once.", "Surface" to "When many points lie on one flat plane, fitting the plane averages out their errors.", "Blending" to "Each method carries its own error estimate. The answer weights them by how sure they are and leaves out any that disagree with the surest one."),
        listOf("distance = c × t ÷ 2" to "How a laser rangefinder works. c is the speed of light, t the time there and back.", "distance = 1 ÷ dioptres" to "Which is why focus is superb at 20 cm and nearly useless at 3 m.", "Z = f × B ÷ shift" to "Depth from motion. B is how far the phone moved, f the focal length."),
        listOf("Glass, mirrors and shiny black surfaces confuse every method.", "Blank walls starve the motion method. Aim at an edge, a switch or a mark.", "This is a sketching tool. Order materials from a tape measure."))
    val map = LessonText(Art.MAP, "One distance is a number. Many distances, each tied to where the phone was standing, are a shape. Walk around and the shape fills in.",
        listOf("Start by sweeping the phone slowly until the target turns pink.", "Mark point: aim at each corner of a room, panel or plot, in order. You get sides and area.", "Sweep: hold it on and move slowly past surfaces, half a metre to three metres away. Dots build up.", "Go over the same area twice from different angles. Repeats are averaged.", "Save, then clean up, measure and export from My captures."),
        listOf("Where the phone is" to "Tracking follows hundreds of small details in view and blends them with the gyroscope and accelerometer, about thirty times a second. That gives position to about a centimetre over a small room.", "From dots to a solid" to "For STL, GLB and OBJ the dots are thickened into a soft cloud and a skin is wrapped round it. The result is closed, so a slicer accepts it."),
        listOf("point = position + direction × distance" to "All in metres, with up always up.", "area = ½ |Σ a × b|" to "Works on any flat outline, tilted or not."),
        listOf("Drift grows with walking distance. Come back to your start and see how far off it lands.", "Fine detail under about 3 cm is lost in a sweep.", "White walls, glass and darkness leave holes."))
    val altitude = LessonText(Art.AIR, "You live at the bottom of an ocean of air. Climb, and there is less of it above you, so it presses less. The barometer in this phone can feel the difference of a single stair.",
        listOf("For floor-to-floor or stair heights: touch Zero here, then climb. This is the accurate part.", "For height above sea level without GPS: set today's sea-level pressure, or type a height you know.", "For height above sea level with GPS: switch it on outdoors and wait a minute while the two are blended."),
        listOf("Why sea-level pressure matters" to "Weather moves pressure by 20 hPa or more, which looks exactly like climbing 170 m. The barometer cannot tell a storm from a staircase, so it needs a reference.", "What GPS adds" to "Satellites know roughly how high you are but wobble by several metres. The barometer is steady but may be off by a fixed amount. Blending keeps the steadiness of one and the truth of the other.", "Sea level is lumpy" to "GPS measures from a smooth mathematical egg. Real sea level rises and dips around it by up to 100 m because gravity is uneven. The app applies that correction where Android provides it."),
        listOf("h = 44 331 × (1 − (p ÷ p₀)^0.1903)" to "International standard atmosphere. p₀ is pressure at sea level.", "1 hPa ≈ 8.4 m" to "Near sea level at 15 °C. At 600 m it is nearer 9 m."),
        listOf("Lifts, air conditioning and closing doors shift indoor pressure by up to a metre's worth.", "Weather drifts. Zero again if more than half an hour passes.", "GPS height indoors is often wrong by tens of metres."))
    val temperature = LessonText(Art.HEAT, "There is no air thermometer in this phone. There are several inside its chips, all feeling the phone's own warmth. Knowing how heat leaks from the hot middle to the cool edge, the air outside can be worked out.",
        listOf("Unplug the phone and take it out of its case.", "Lay it on something that does not conduct, such as cloth or wood, out of the sun.", "Leave it ten minutes with only this screen open. Holding it adds your own 34 °C.", "Compare with a real thermometer and enter the value once. The offset is remembered."),
        listOf("Which thermometers" to "The barometer and motion chips each carry one, to correct their own drift. Some phones share these with apps. The battery always reports its temperature.", "The leak model" to "Heat flows from core to edge to air, and each step's temperature drop is roughly in proportion. So the drop from core to edge tells you the drop from edge to air.", "Settling" to "A warm phone in cool air follows an exponential curve. Three points on that curve are enough to say where it will end, shown under Live data."),
        listOf("air = edge − β (core − edge) + offset" to "β starts at 0.45 and is fitted once you give two reference readings."),
        listOf("Heavy use, charging, sunlight or a pocket all spoil it for ten minutes or more.", "Out of the box expect errors of several degrees. Calibration is what makes it useful.", "Not for medicine, food safety or anything that matters."))
    val metal = LessonText(Art.FIELD, "Steel draws the Earth's magnetic field in towards itself. Slide the phone across a wall and the dent in the field gives the steel away.",
        listOf("Hold the phone at arm's length from metal and touch Zero in clear air.", "Lay the back of the phone flat on the wall. The sensor is usually near the top, so lead with that end.", "Slide slowly. When the rings grow, go back and forth to find the peak, then do the same up and down.", "A row of peaks in a line is a bar, pipe or stud. One lonely peak is a screw.", "Use How deep? on the strongest spot."),
        listOf("Only iron and its relatives" to "Copper, aluminium, brass and most stainless steel barely touch a steady field. Real metal detectors make their own changing field to find those. A phone only listens.", "Why it is not fooled when you turn" to "The gyroscope tracks the phone's direction, so the reading is compared with the zero in room directions. Without that, turning by one degree would look like almost 1 µT of steel.", "Telling materials apart" to "Size of change separates a trace, plain steel and a magnet. For wood, copper, gypsum and the rest, use Material, which adds the sound of a knock."),
        listOf("B falls as 1 ÷ r³" to "For a compact object such as a bolt.", "B falls as 1 ÷ r²" to "For a long bar or pipe in the Earth's field.", "depth = s ÷ (ⁿ√(B₁ ÷ B₂) − 1)" to "From two readings a spacer s apart, with n = 2 for a bar and 3 for a bolt."),
        listOf("Reach is short: a few centimetres for a screw, 10 to 20 cm for heavy rebar.", "Rebar mesh, steel doors and magnetic phone cases swamp everything.", "No reading does not mean nothing is there."))
    val wire = LessonText(Art.WIRE, "Current makes a magnetic field. Mains current swings back and forth 50 or 60 times a second, and so does its field. This tool listens for exactly that rhythm.",
        listOf("Choose the mains frequency for where you are.", "Turn on something hungry on that circuit: a kettle or heater. No current, no field.", "Hold the phone still against the wall for two seconds at a time, then move a few centimetres.", "For amps and watts, enter the cable type and distance. Then calibrate once with an appliance whose watts you know."),
        listOf("Hearing a fast beat with slow ears" to "The magnetometer samples only about 100 times a second. A 60 Hz wave sampled at 100 Hz looks like a 40 Hz one. Because the true frequency is known, its size can still be worked out from the exact time of each sample.", "The 50 Hz trap" to "Sampled at exactly 100 Hz, a 50 Hz wave is caught at the same two points every swing, and its size cannot be recovered. The screen warns you when your phone is in that trap.", "Why twin cable is quiet" to "Live and neutral carry equal and opposite currents side by side. Their fields almost cancel, leaving a remnant that fades with the square of distance."),
        listOf("I = 5 × B × r" to "Single core. I in amps, B in µT rms, r in metres.", "I = 5 × B × (r² − s²÷4) ÷ s" to "Twin cable with cores s apart.", "P = V × I × pf" to "Real power, once voltage and power factor are known."),
        listOf("A live wire with nothing switched on is invisible here, and just as dangerous.", "Transformers, chargers and motors hum loudly and will fool it.", "Never touch or open anything on the strength of this reading."))
    val material = LessonText(Art.KNOCK, "Knock on a door, then on a pan. You know which is which with your eyes shut. This tool does the same: it listens to how a surface rings and checks whether it is magnetic.",
        listOf("Hold the phone away from metal and touch Zero magnet.", "Rest the phone on the surface, touch Listen, and knock once beside it. Use the same coin each time.", "Read the guess. At first it is only a rough one.", "Teach it: store four or five knocks for each material you care about. From then on it compares with your own samples."),
        listOf("What it hears" to "Stiff, light materials ring high. Soft ones ring low. Metal goes on ringing because little of the sound is lost inside it, while wood and gypsum swallow it within milliseconds.", "What the magnet adds" to "Steel and aluminium can sound alike. Only one of them moves the magnetometer.", "How it decides" to "Each knock becomes twelve numbers: pitch, brightness, fade time, loudness in eight bands, and magnetism. The nearest stored knocks vote, and closer ones count for more."),
        listOf("familiarity = e^(−1.2 d²)" to "d is the distance to the nearest stored sample. Low familiarity means it has not met this before."),
        listOf("Shape and thickness change the sound as much as material does. A thin pipe is not a thick plate.", "Noise, a different coin or a phone case will shift results.", "Teach and test in the same way, in the same kind of place."))
    val draw = LessonText(Art.PEN, "The phone always knows where it is in the room, to about a centimetre. Hold a button while you move it, and the path becomes a line you can walk around, clean up and print.",
        listOf("Stand somewhere bright with things to look at. Plain walls make it wander.", "Hold the green pad or a volume key, move the phone, and let go to end the line.", "25 cm ahead puts the pen tip in front, where you can watch it. At phone draws where the phone itself is.", "Move at a steady, medium pace.", "Save, then use Smooth, Flatten and Close shape before exporting."),
        listOf("Why not just motion sensors?" to "To get position from acceleration you add it up twice, and tiny errors grow with the square of time. After ten seconds you would be metres out. Watching the room fixes that thirty times a second.", "Flatten" to "Finds the plane that passes closest to every point and presses the drawing onto it. Good for making a clean SVG or DXF.", "Smooth" to "Pulls each point towards its neighbours and then pushes back slightly, so tremor goes but size stays."),
        listOf("error ≈ ½ × a × t²" to "A bias of 0.05 m/s² becomes 2.5 m after ten seconds. That is why the camera is needed."),
        listOf("Covering the camera stops tracking and ends the line.", "Fast flicks blur the view and skip.", "Expect about 1 cm of wobble, so draw big."))
}
