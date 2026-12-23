package com.ab0x.spatial.device

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.altitude.AltitudeConverter
import android.os.Build
import android.os.Looper
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.round

class Fix(val lat: Double, val lon: Double, val ellipsoid: Double, val msl: Double?, val vAcc: Double, val hAcc: Double, val sats: Int?, val at: Long)

fun Context.granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

/** Satellite fixes while [on], with height converted from the GPS ellipsoid to sea level where Android can do it. */
@SuppressLint("MissingPermission")
@Composable
fun rememberFix(on: Boolean): State<Fix?> {
    val c = LocalContext.current
    val out = remember { mutableStateOf<Fix?>(null) }
    var raw by remember { mutableStateOf<Location?>(null) }
    DisposableEffect(on) {
        val lm = c.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val l = LocationListener { raw = it }
        val ok = on && c.granted(Manifest.permission.ACCESS_FINE_LOCATION)
        if (ok) runCatching { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, l, Looper.getMainLooper()) }
        if (!on) { raw = null; out.value = null }
        onDispose { lm.removeUpdates(l) }
    }
    LaunchedEffect(raw) {
        val r = raw ?: return@LaunchedEffect
        if (!r.hasAltitude()) return@LaunchedEffect
        val msl = if (Build.VERSION.SDK_INT >= 34) withContext(Dispatchers.IO) {
            runCatching { if (!r.hasMslAltitude()) AltitudeConverter().addMslAltitudeToLocation(c, r); r.mslAltitudeMeters }.getOrNull()
        } else null
        out.value = Fix(r.latitude, r.longitude, r.altitude, msl, if (r.hasVerticalAccuracy()) r.verticalAccuracyMeters.toDouble() else 12.0,
            r.accuracy.toDouble(), r.extras?.getInt("satellites")?.takeIf { it > 0 }, System.currentTimeMillis())
    }
    return out
}

class Weather(val qnh: Double, val airC: Double)

/** Sea-level pressure from open-meteo.com. Position is rounded to about 10 km before it leaves the phone. */
suspend fun fetchWeather(lat: Double, lon: Double): Weather? = withContext(Dispatchers.IO) {
    runCatching {
        fun r(v: Double) = String.format(Locale.US, "%.1f", round(v * 10) / 10)
        val u = URL("https://api.open-meteo.com/v1/forecast?latitude=${r(lat)}&longitude=${r(lon)}&current=pressure_msl,temperature_2m")
        val h = u.openConnection() as HttpURLConnection; h.connectTimeout = 8000; h.readTimeout = 8000
        val j = JSONObject(h.inputStream.bufferedReader().use { it.readText() }).getJSONObject("current")
        Weather(j.getDouble("pressure_msl"), j.getDouble("temperature_2m"))
    }.getOrNull()
}
