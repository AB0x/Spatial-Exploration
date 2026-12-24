package com.ab0x.spatial.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.ab0x.spatial.core.*
import com.ab0x.spatial.device.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

private class Event(val at: Long, var last: Long, var top: Double)

/** Sonar state, written by the audio thread and read by the screen. */
private class Sonar(val doppler: Doppler) { val fall = Fall(2 * doppler.reach + 1, 150); var echo by mutableStateOf<Doppler.Echo?>(null); @Volatile var pending: Doppler.Echo? = null; private val buf = FloatArray(doppler.size); private var have = 0
    fun feed(x: FloatArray) { System.arraycopy(buf, x.size, buf, 0, buf.size - x.size); System.arraycopy(x, 0, buf, buf.size - x.size, x.size); have += x.size; if (have >= buf.size) pending = doppler.run(buf) } }

/** What is sounding and listening right now. */
private class Running { @Volatile var now: Turn? = null
    class Turn { @Volatile var over = false; var tone: Tone? = null; var mic: Mic? = null; fun end() { over = true; tone?.stop(); mic?.stop() } } }

@Composable
fun MovementScreen(prefs: Prefs, start: Int, back: () -> Unit) {
    val c = LocalContext.current; val paint = Paint.PURPLE; var tab by remember { mutableIntStateOf(start) }; var way by remember { mutableIntStateOf(0) }; var on by remember { mutableStateOf(Demo.on) }
    val events = remember { mutableStateListOf<Event>() }; val trail = remember { mutableStateListOf<Float>() }
    val sonar = remember { Sonar(Doppler(RATE, 19000.0)) }; val stir = remember { Stir() }; val ear = remember { RadioEar(c) }; var learnLeft by remember { mutableIntStateOf(0) }; val tick by rememberTick(60); var level by remember { mutableDoubleStateOf(0.0) }; var micBad by remember { mutableStateOf(false) }
    fun note(moving: Boolean, v: Double) { val now = System.currentTimeMillis(); trail += v.toFloat(); if (trail.size > 200) trail.removeAt(0); val e = events.firstOrNull(); if (moving) { if (e != null && now - e.last < 1500) { e.last = now; e.top = max(e.top, v) } else { events.add(0, Event(now, now, v)); if (events.size > 30) events.removeAt(30) } } }

    // Started and stopped by the app coming and going, not by redrawing: Android stops redrawing first, which could leave the tone on.
    val run = remember { Running() }
    WhileShown(on, way, Demo.on, start = { val my = Running.Turn(); run.now = my; trail.clear()
        if (on && way == 0) { sonar.doppler.relearn()
            if (Demo.on) Thread { val r = Random(3); var k = 0; val fs = RATE; while (!my.over) { val t0 = k * 2048L; val b = FloatArray(2048) { i -> val t = (t0 + i) / fs.toDouble(); val v = .9 * sin(t * .9) * (if ((t % 9) in 2.5..7.5) 1.0 else 0.0); (.3 * sin(2 * PI * 19000 * t) + (if (v != 0.0) .3 * .008 * sin(2 * PI * 19000 * t + 696 * -cos(t * .9) / .9 * .9) else 0.0) + r.nextGaussian() * .0004).toFloat() }; sonar.feed(b); k++; Thread.sleep(43) } }.start()
            else { my.tone = Tone(19000.0, .5f); my.mic = Mic(c, 2048, false) { x, _ -> sonar.feed(x) }.also { it.start() } } }
        if (on && way == 1 && !Demo.on) { ear.onBlue = { id, rssi, ns -> stir.add(id, ns / 1e9, rssi.toDouble()) }; ear.start(setOf(Kind.BLUETOOTH)) }
        my.mic?.let { m -> Thread { Thread.sleep(1500); if (!my.over) micBad = m.failed }.start() }
    }, stop = { run.now?.end(); run.now = null; ear.stop(); ear.onBlue = null })
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_PAUSE) { if (!Demo.on) on = false }
    LaunchedEffect(on, way) { while (on) { if (way == 0) { sonar.pending?.let { e -> sonar.pending = null; sonar.echo = e; val f = FloatArray(e.slice.size) { e.slice[it].toFloat() }; sonar.fall.add(f, -88f, -38f); level = e.strength; if (sonar.doppler.ready) note(e.moving, e.strength) }; delay(30) }
        else { level = if (Demo.on) .35 + max(0.0, 1.8 * sin(System.currentTimeMillis() / 2600.0)) else stir.level(android.os.SystemClock.elapsedRealtimeNanos() / 1e9); note(level > 1, level); delay(120) } } }
    LaunchedEffect(learnLeft > 0) { if (learnLeft > 0) { stir.startLearning(); while (learnLeft > 0) { delay(1000); learnLeft-- }; stir.stopLearning() } }

    ToolFrame("Movement", paint, back, listOf("Measure", "Live data", "How it works"), tab, { tab = it }) {
        if (tab == 2) { Lesson(Signals.movement, paint); return@ToolFrame }
        Pad(top = 14.dp) { Pick(listOf(0 to "Sound echo", 1 to "Bluetooth ripple"), way, paint) { way = it; events.clear() } }
        Gate(if (way == 0) Perms.mic else Perms.place + Perms.blue, if (way == 0) "The speaker plays a very high steady tone and the microphone listens for its echo off anything that moves. Sound is analysed as it arrives and never stored." else "Every Bluetooth device nearby keeps announcing itself. A body crossing the path makes those signals ripple. Listening needs the nearby devices and location permissions.", paint) {
            val e = sonar.echo; val moving = tick >= 0 && on && (if (way == 0) e?.moving == true else level > 1)
            if (tab == 0) Pad(top = 16.dp) {
                val deaf = way == 0 && on && e != null && !e.heard; val learning = way == 0 && on && !sonar.doppler.ready && !deaf
                Txt(when { !on -> "Off"; deaf -> "No tone heard"; learning -> "Learning the still room"; learnLeft > 0 -> "Learning the still room, $learnLeft s"; moving -> "Movement"; else -> "Still" }, T.hero.copy(fontSize = T.big.fontSize * 1.25f, lineHeight = T.big.lineHeight * 1.25f), if (moving) paint.color else ink.text)
                if (way == 0) { val s = e?.speed ?: 0.0; Txt(when { !on -> "Prop the phone up facing the area, step back and press Start."; deaf -> "The microphone cannot hear the tone. Turn media volume up to about half, take off a thick case, and unplug earphones."; moving && s > 0 -> "Coming closer at ${s.f(1)} m/s"; moving && s < 0 -> "Going away at ${(-s).f(1)} m/s"; else -> "Reaches roughly 1 to 3 metres" }, T.body, ink.dim, Modifier.heightIn(min = 46.dp))
                    FallView(sonar.fall, Modifier.fillMaxWidth().height(230.dp)) { drawLine(Color(0x88FFFFFF), Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), 1f) }
                    Row(Modifier.fillMaxWidth().padding(top = 5.dp)) { Txt("Going away", T.tick, ink.dim, Modifier.weight(1f)); Txt("Still", T.tick, ink.dim); Txt("Coming closer", T.tick, ink.dim, Modifier.weight(1f), align = androidx.compose.ui.text.style.TextAlign.End) }
                } else { Txt(when { !on -> "Works through a doorway or thin wall. Best with a second phone or speaker a few metres away."; stir.emitters < 1 && !Demo.on -> ear.notes[Kind.BLUETOOTH] ?: "Waiting for Bluetooth devices nearby"; else -> "Watching ${if (Demo.on) 6 else stir.emitters} devices" }, T.body, ink.dim, Modifier.heightIn(min = 46.dp)); Graph(listOf(Line(trail.toFloatArray(), paint.color, "Ripple")), "1 or more means movement", Modifier.fillMaxWidth().height(230.dp), 2f, 1, true) }
                if (micBad && way == 0) Txt("The microphone did not open. Close other apps that record.", T.body, m = Modifier.padding(top = 10.dp)); if (on && way == 0 && !Demo.on && remember(tick / 20) { c.mediaMuted() }) Txt("Media volume is at zero, so no tone is going out. Turn it up to about half.", T.body, m = Modifier.padding(top = 10.dp))
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn(if (on) "Stop" else "Start", if (on) null else paint, Modifier.weight(1f)) { on = !on }; Btn("Learn still room", m = Modifier.weight(1f), on = on && learnLeft == 0) { if (way == 0) sonar.doppler.relearn() else learnLeft = 10 } }
                Head("What happened"); if (events.isEmpty()) Txt("Nothing yet.", T.body, ink.dim) else { val f = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }; Params(events.take(12).map { Param(f.format(Date(it.at)), "${max(.1, (it.last - it.at) / 1000.0).f(1)} s", if (way == 0) "echo up to ${it.top.f(0)} dB above the still room" else "ripple up to ${it.top.f(1)}") }) }
                if (way == 0) Note("Children, and many pets, can hear a 19 kHz tone. Keep it short around them.", paint)
            } else Pad { if (way == 0) { val d = sonar.doppler; Graph(listOf(Line(e?.slice?.copyOf() ?: FloatArray(0), paint.color, "Echo")), "dB below the tone", Modifier.fillMaxWidth().height(210.dp), 40f, 0, tail = "± ${(d.reach * d.speedPerBin).f(1)} m/s"); Spacer(Modifier.height(8.dp))
                Params(listOf(Param("Speed", "${(e?.speed ?: 0.0).f(2)} m/s", "plus is towards the phone"), Param("Echo from things coming closer", "${(e?.towards ?: 0.0).f(1)} dB", "movement counts from 5 dB"), Param("Echo from things going away", "${(e?.away ?: 0.0).f(1)} dB"), Param("Tone sent", "19 000 Hz"), Param("Tone heard at", "${(e?.carrier ?: Double.NaN).f(0)} dB", "below ${Doppler.DEAF.f(0)} means the speaker is muted or covered"), Param("Finest speed step", "${(d.speedPerBin * 100).f(1)} cm/s"), Param("Shift for 1 m/s", "${(2 * 19000 / 343.0).f(0)} Hz"), Param("Analysis window", "${(8192 / 48.0).f(0)} ms, every 43 ms"), Param("Still room learned", if (d.ready) "yes" else "not yet"))) }
                else { Graph(listOf(Line(trail.toFloatArray(), paint.color, "Ripple")), "relative to a still room", Modifier.fillMaxWidth().height(210.dp), 2f, 2, true); Spacer(Modifier.height(8.dp)); Params(listOf(Param("Ripple now", level.f(2)), Param("Devices heard", "${if (Demo.on) 6 else stir.emitters}"), Param("Packets", "${ear.packets[Kind.BLUETOOTH] ?: 0}"), Param("Still room learned", if (stir.ready) "yes" else "no, using a typical value"), Param("Window", "2.5 s"), Param("Status", ear.notes[Kind.BLUETOOTH] ?: "listening"))) }
            }
        }
    }
}
