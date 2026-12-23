package com.ab0x.spatial.device

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import java.util.Random
import java.util.Timer
import kotlin.concurrent.fixedRateTimer
import kotlin.math.*

/** Latest second or more of one sensor, with timing taken from the hardware timestamps. */
class Stream(val sensor: Sensor?) {
    private val v = Array(6) { FloatArray(CAP) }
    private val t = LongArray(CAP)
    private var head = 0
    var total = 0L; private set
    var channels = 1; private set
    var accuracy = -1; internal set
    val live get() = total > 0
    var tap: ((Long, FloatArray) -> Unit)? = null

    @Synchronized internal fun push(ts: Long, x: FloatArray) {
        channels = min(6, x.size)
        for (c in 0 until channels) v[c][head] = x[c]
        t[head] = ts; head = (head + 1) % CAP; total++
        tap?.invoke(ts, x)
    }

    private fun idx(back: Int) = (head - 1 - back + 2 * CAP) % CAP
    private fun have(n: Int) = min(n.toLong(), min(total, CAP.toLong())).toInt()

    @Synchronized fun last(c: Int = 0) = if (total == 0L) Float.NaN else v[c][idx(0)]
    @Synchronized fun series(c: Int, n: Int): FloatArray { val k = have(n); return FloatArray(k) { v[c][idx(k - 1 - it)] } }
    @Synchronized fun times(n: Int): DoubleArray { val k = have(n); val z = if (k > 0) t[idx(k - 1)] else 0; return DoubleArray(k) { (t[idx(k - 1 - it)] - z) / 1e9 } }
    fun mean(c: Int, n: Int): Double { val s = series(c, n); return if (s.isEmpty()) Double.NaN else s.average() }
    fun sigma(c: Int, n: Int): Double { val s = series(c, n); if (s.size < 3) return 0.0; val m = s.average(); return sqrt(s.sumOf { (it - m) * (it - m) } / (s.size - 1)) }
    fun rate(): Double { val x = times(120); return if (x.size < 3 || x.last() <= 0) 0.0 else (x.size - 1) / x.last() }
    fun jitterMs(): Double { val x = times(120); if (x.size < 4) return 0.0; val d = x.toList().zipWithNext { a, b -> b - a }; val m = d.average(); return sqrt(d.sumOf { (it - m) * (it - m) } / d.size) * 1000 }

    companion object { const val CAP = 1024 }
}

object Hub {
    private val thread = HandlerThread("sensors").apply { start() }
    private val handler = Handler(thread.looper)
    fun manager(c: Context) = c.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    fun all(c: Context): List<Sensor> = manager(c).getSensorList(Sensor.TYPE_ALL)

    /** Chip thermometers that some makers publish under private types (Pixel: barometer and motion chips). */
    fun chipThermometers(c: Context) = all(c).filter {
        it.type != Sensor.TYPE_AMBIENT_TEMPERATURE && (it.stringType.contains("temp", true) || it.name.contains("temperature", true)) &&
            it.reportingMode != Sensor.REPORTING_MODE_ONE_SHOT
    }

    fun listen(c: Context, s: Sensor, periodUs: Int, out: Stream): () -> Unit {
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) = out.push(e.timestamp, e.values)
            override fun onAccuracyChanged(s: Sensor?, a: Int) { out.accuracy = a }
        }
        val ok = runCatching { manager(c).registerListener(l, s, periodUs, handler) }.getOrDefault(false)
        return { if (ok) manager(c).unregisterListener(l) }
    }
}

/** Invented readings, so every tool can be explored on a phone that lacks the sensor. Always labelled on screen. */
object Demo {
    var on by mutableStateOf(false)
    /** Set only by the automated test: see ArEngine.rehearse. */
    @Volatile var rehearse = false
    private val r = Random(7)
    private fun n(s: Double) = (r.nextGaussian() * s).toFloat()

    fun period(type: Int) = when (type) { Sensor.TYPE_PRESSURE -> 40L; Sensor.TYPE_LIGHT, Sensor.TYPE_PROXIMITY, TEMP, TEMP2 -> 200L; else -> 10L }
    const val TEMP = -101; const val TEMP2 = -102

    fun value(type: Int, t: Double): FloatArray {
        val yaw = 0.7 + 0.25 * sin(t / 5); val pitch = 0.12 * sin(t / 3.1); val roll = 0.1 * cos(t / 2.3)
        return when (type) {
            Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER_UNCALIBRATED ->
                floatArrayOf((9.8 * sin(roll)).toFloat() + n(.02), (9.8 * sin(pitch)).toFloat() + n(.02), (9.8 * cos(roll) * cos(pitch)).toFloat() + n(.02))
            Sensor.TYPE_LINEAR_ACCELERATION -> floatArrayOf(n(.05), n(.05), n(.06))
            Sensor.TYPE_GYROSCOPE, Sensor.TYPE_GYROSCOPE_UNCALIBRATED -> floatArrayOf((0.04 * cos(t / 3)).toFloat() + n(.003), (0.04 * sin(t / 2)).toFloat() + n(.003), (0.05 * cos(t / 5)).toFloat() + n(.003))
            Sensor.TYPE_MAGNETIC_FIELD, Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED -> {
                val near = exp(-((t % 9 - 5.5) / 1.3).pow(2)); val ac = 2.4 * sin(2 * PI * 60 * t)
                floatArrayOf((17 + 9 * near + ac).toFloat() + n(.35), (-3 + 14 * near + ac * .5).toFloat() + n(.35), (-34 - 27 * near).toFloat() + n(.35), 2f, -1f, 4f)
            }
            Sensor.TYPE_PRESSURE -> floatArrayOf((943.62 + 0.05 * sin(t / 9)).toFloat() + n(.012))
            Sensor.TYPE_LIGHT -> floatArrayOf((412 + 30 * sin(t / 4)).toFloat())
            Sensor.TYPE_PROXIMITY -> floatArrayOf(5f)
            Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR -> {
                val y = if (type == Sensor.TYPE_GAME_ROTATION_VECTOR) 0.0 else yaw
                floatArrayOf((sin(pitch / 2)).toFloat(), (sin(roll / 2)).toFloat(), (-sin(y / 2)).toFloat(), cos(y / 2).toFloat())
            }
            TEMP -> floatArrayOf((29.3 + 0.9 * exp(-t / 60)).toFloat() + n(.02))
            TEMP2 -> floatArrayOf((31.8 + 1.2 * exp(-t / 60)).toFloat() + n(.02))
            else -> floatArrayOf((sin(t)).toFloat())
        }
    }

    fun feed(type: Int, out: Stream): () -> Unit {
        val t0 = SystemClock.elapsedRealtimeNanos(); val p = period(type); var k = 0L
        val timer: Timer = fixedRateTimer("demo", true, 0, p) { k++; val s = k * p / 1000.0 + r.nextDouble() * 3e-4; out.push(t0 + (s * 1e9).toLong(), value(type, s)) }
        return { timer.cancel() }
    }
}

/** Streams [sensor] while on screen. [type] picks the stand-in signal when demo mode is on. */
@Composable
fun rememberStream(sensor: Sensor?, type: Int = sensor?.type ?: 0, periodUs: Int = SensorManager.SENSOR_DELAY_GAME): Stream {
    val c = LocalContext.current; val demo = Demo.on
    val s = remember(sensor, type, demo) { Stream(sensor) }
    DisposableEffect(s, periodUs) {
        val stop = if (demo) Demo.feed(type, s) else if (sensor != null) Hub.listen(c, sensor, periodUs, s) else ({})
        onDispose { stop() }
    }
    return s
}

@Composable
fun rememberStream(type: Int, periodUs: Int = SensorManager.SENSOR_DELAY_GAME): Stream {
    val c = LocalContext.current
    return rememberStream(remember(type) { Hub.manager(c).getDefaultSensor(type) }, type, periodUs)
}

/** Changes every [ms]; reading it redraws the caller at that pace instead of at sensor speed. */
@Composable
fun rememberTick(ms: Long = 50): State<Long> {
    val t = remember { mutableLongStateOf(0L) }
    LaunchedEffect(ms) { while (true) { delay(ms); t.longValue++ } }
    return t
}
