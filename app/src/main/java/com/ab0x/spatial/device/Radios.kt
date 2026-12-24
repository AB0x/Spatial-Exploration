package com.ab0x.spatial.device

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbManager
import android.location.GnssStatus
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.net.wifi.rtt.RangingRequest
import android.net.wifi.rtt.RangingResult
import android.net.wifi.rtt.RangingResultCallback
import android.net.wifi.rtt.WifiRttManager
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.telephony.*
import androidx.core.content.ContextCompat
import com.ab0x.spatial.core.*
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.*

enum class Kind(val title: String) { WIFI("Wi-Fi"), BLUETOOTH("Bluetooth"), CELL("Cellular"), SATELLITE("Satellites") }

class Emitter(val kind: Kind, val id: String, val name: String, val mhz: Double, val width: Double, val dbm: Double, val detail: String,
              val azimuth: Float = 0f, val elevation: Float = 0f, val used: Boolean = false, val at: Long = SystemClock.elapsedRealtime()) {
    var metres = Double.NaN; var metresSd = Double.NaN
}

object Perms {
    val place = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    val wifi = if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.NEARBY_WIFI_DEVICES) else emptyList()
    val blue = if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT) else emptyList()
    val mic = listOf(Manifest.permission.RECORD_AUDIO)
}

/** Listens through every radio at once. Each part starts only if it is allowed and switched on, and says so if not. */
@SuppressLint("MissingPermission")
class RadioEar(private val c: Context) {
    val heard = ConcurrentHashMap<String, Emitter>(); val notes = ConcurrentHashMap<Kind, String>(); val packets = ConcurrentHashMap<Kind, Int>()
    var onBlue: ((String, Int, Long) -> Unit)? = null
    var throttled = true; private set
    var scans = 0; private set
    var lastScan = 0L; private set
    private val main = Handler(Looper.getMainLooper()); private var on = false; private val stops = ArrayList<() -> Unit>()
    private val wm = c.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val pm = c.packageManager

    fun list(k: Kind, fresh: Long = if (k == Kind.WIFI) 70_000 else 12_000): List<Emitter> { val t = SystemClock.elapsedRealtime(); return heard.values.filter { it.kind == k && t - it.at < fresh }.sortedByDescending { it.dbm } }
    fun link() = runCatching { @Suppress("DEPRECATION") wm?.connectionInfo?.takeIf { it.networkId != -1 || it.rssi > -127 } }.getOrNull()

    private fun again(ms: Long, f: () -> Unit) { val r = object : Runnable { override fun run() { if (on) { runCatching(f); main.postDelayed(this, ms) } } }; r.run(); stops += { main.removeCallbacks(r) } }
    private fun put(e: Emitter) { heard[e.id] = e; packets.merge(e.kind, 1, Int::plus) }

    fun start(kinds: Set<Kind> = Kind.entries.toSet()) {
        if (on) return; on = true
        if (Kind.WIFI in kinds) part(Kind.WIFI, ::wifi); if (Kind.BLUETOOTH in kinds) part(Kind.BLUETOOTH, ::blue); if (Kind.CELL in kinds) part(Kind.CELL, ::cell); if (Kind.SATELLITE in kinds) part(Kind.SATELLITE, ::sky)
    }
    private fun part(k: Kind, f: () -> String?) { val n = runCatching(f).getOrElse { if (it is SecurityException) "Not allowed yet" else "Could not start: ${it.javaClass.simpleName}" }; if (n != null) notes[k] = n else notes.remove(k) }
    fun stop() { on = false; stops.forEach { runCatching(it) }; stops.clear() }

    private fun wifi(): String? {
        val w = wm ?: return "No Wi-Fi in this phone"; if (!w.isWifiEnabled) return "Wi-Fi is switched off"
        if (!c.granted(Manifest.permission.ACCESS_FINE_LOCATION)) return "Needs location permission"
        val rx = object : BroadcastReceiver() { override fun onReceive(x: Context?, i: Intent?) { scans++; lastScan = SystemClock.elapsedRealtime(); read(w) } }
        ContextCompat.registerReceiver(c, rx, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION), ContextCompat.RECEIVER_EXPORTED); stops += { c.unregisterReceiver(rx) }
        throttled = Build.VERSION.SDK_INT < 30 || w.isScanThrottleEnabled
        read(w); again(if (throttled) 31_000 else 4_000) { @Suppress("DEPRECATION") w.startScan() }
        if (pm.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT)) again(1500) { range() }
        return null
    }
    private fun read(w: WifiManager) { for (r in runCatching { w.scanResults }.getOrDefault(emptyList())) {
        val wide = when (r.channelWidth) { 1 -> 40; 2 -> 80; 3 -> 160; 4 -> 160; 5 -> 320; else -> 20 }; val mid = if (wide == 20 || r.centerFreq0 == 0) r.frequency else r.centerFreq0
        val std = if (Build.VERSION.SDK_INT >= 30) when (r.wifiStandard) { 4 -> "Wi-Fi 4"; 5 -> "Wi-Fi 5"; 6 -> "Wi-Fi 6"; 8 -> "Wi-Fi 7"; else -> "Older Wi-Fi" } else "Wi-Fi"
        @Suppress("DEPRECATION") val e = Emitter(Kind.WIFI, r.BSSID, r.SSID.ifEmpty { "Hidden network" }, mid.toDouble(), wide.toDouble(), r.level.toDouble(),
            "Channel ${Freq.wifiChannel(r.frequency)}, $wide MHz wide, $std" + if (r.is80211mcResponder) ", can measure distance" else "", at = SystemClock.elapsedRealtime() - max(0, SystemClock.elapsedRealtime() - r.timestamp / 1000))
        heard[e.id]?.let { o -> e.metres = o.metres; e.metresSd = o.metresSd }; put(e) } }
    private fun range() {
        val rtt = c.getSystemService(WifiRttManager::class.java) ?: return; if (!rtt.isAvailable) return
        val l = wm!!.scanResults.filter { it.is80211mcResponder }.sortedByDescending { it.level }.take(RangingRequest.getMaxPeers()); if (l.isEmpty()) return
        rtt.startRanging(RangingRequest.Builder().addAccessPoints(l).build(), c.mainExecutor, object : RangingResultCallback() {
            override fun onRangingFailure(code: Int) {}
            override fun onRangingResults(rs: MutableList<RangingResult>) { rs.filter { it.status == RangingResult.STATUS_SUCCESS }.forEach { r -> heard[r.macAddress.toString()]?.let { it.metres = r.distanceMm / 1000.0; it.metresSd = r.distanceStdDevMm / 1000.0 } } }
        })
    }

    private fun blue(): String? {
        val a = (c.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter ?: return "No Bluetooth in this phone"; if (!a.isEnabled) return "Bluetooth is switched off"
        if (Perms.blue.any { !c.granted(it) }) return "Needs nearby-devices permission"
        val s = a.bluetoothLeScanner ?: return "Bluetooth is not ready"
        val cb = object : ScanCallback() {
            override fun onScanResult(t: Int, r: ScanResult) {
                val rec = r.scanRecord; val m = rec?.manufacturerSpecificData?.takeIf { it.size() > 0 }?.keyAt(0); val who = maker[m]
                put(Emitter(Kind.BLUETOOTH, r.device.address, rec?.deviceName ?: who?.let { "$it device" } ?: "Unnamed device", 2441.0, 2.0, r.rssi.toDouble(), listOfNotNull(who, if (r.isConnectable) "accepts connections" else "broadcast only", if (r.txPower != ScanResult.TX_POWER_NOT_PRESENT) "sends at ${r.txPower} dBm" else null).joinToString(", ")))
                onBlue?.invoke(r.device.address, r.rssi, r.timestampNanos)
            }
            override fun onScanFailed(e: Int) { notes[Kind.BLUETOOTH] = "Scan refused by Android (code $e). Wait half a minute." }
        }
        s.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).setLegacy(false).build(), cb); stops += { s.stopScan(cb) }; return null
    }

    private fun cell(): String? {
        if (!pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) return "No cellular radio"; if (!c.granted(Manifest.permission.ACCESS_FINE_LOCATION)) return "Needs location permission"
        val tm = c.getSystemService(TelephonyManager::class.java)
        fun take(l: List<CellInfo>?) { if (l.isNullOrEmpty()) { if (list(Kind.CELL).isEmpty()) notes[Kind.CELL] = "No cells reported. Check aeroplane mode and location." } else { notes.remove(Kind.CELL); l.mapNotNull(::cellOf).forEach(::put) } }
        take(runCatching { tm.allCellInfo }.getOrNull())
        again(4000) { tm.requestCellInfoUpdate(c.mainExecutor, object : TelephonyManager.CellInfoCallback() { override fun onCellInfo(l: MutableList<CellInfo>) = take(l) }) }
        return notes[Kind.CELL]
    }
    private fun cellOf(i: CellInfo): Emitter? {
        fun ok(v: Int) = v != CellInfo.UNAVAILABLE
        val who = (i.cellIdentity.operatorAlphaShort ?: "").toString(); val here = if (i.isRegistered) "in use" else "neighbour"
        return when (i) {
            is CellInfoLte -> { val d = i.cellIdentity; val f = if (ok(d.earfcn)) Freq.lte(d.earfcn) else null; if (f == null) null else Emitter(Kind.CELL, "4G ${d.earfcn} ${d.pci}", "4G band ${f.second}", f.first, if (ok(d.bandwidth) && d.bandwidth > 0) d.bandwidth / 1000.0 else 10.0, i.cellSignalStrength.rsrp.let { if (ok(it)) it else -140 }.toDouble(), listOf(who, here, "cell ${d.pci}").filter { it.isNotEmpty() }.joinToString(", "), used = i.isRegistered) }
            is CellInfoNr -> { val d = i.cellIdentity as CellIdentityNr; val s = i.cellSignalStrength as CellSignalStrengthNr; val p = if (ok(s.ssRsrp)) s.ssRsrp else s.csiRsrp; if (!ok(d.nrarfcn) || !ok(p)) null else Emitter(Kind.CELL, "5G ${d.nrarfcn} ${d.pci}", "5G", Freq.nr(d.nrarfcn), 60.0, p.toDouble(), listOf(who, here, "cell ${d.pci}").filter { it.isNotEmpty() }.joinToString(", "), used = i.isRegistered) }
            is CellInfoWcdma -> { val d = i.cellIdentity; if (!ok(d.uarfcn)) null else Emitter(Kind.CELL, "3G ${d.uarfcn} ${d.psc}", "3G", Freq.wcdma(d.uarfcn), 5.0, i.cellSignalStrength.dbm.toDouble(), listOf(who, here).filter { it.isNotEmpty() }.joinToString(", "), used = i.isRegistered) }
            is CellInfoGsm -> { val d = i.cellIdentity; val f = if (ok(d.arfcn)) Freq.gsm(d.arfcn) else Double.NaN; if (f.isNaN()) null else Emitter(Kind.CELL, "2G ${d.arfcn} ${d.cid}", "2G", f, .2, i.cellSignalStrength.dbm.toDouble(), listOf(who, here).filter { it.isNotEmpty() }.joinToString(", "), used = i.isRegistered) }
            else -> null
        }
    }

    private fun sky(): String? {
        if (!c.granted(Manifest.permission.ACCESS_FINE_LOCATION)) return "Needs location permission"; val lm = c.getSystemService(LocationManager::class.java)
        if (!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) return "Location is switched off"
        val cb = object : GnssStatus.Callback() { override fun onSatelliteStatusChanged(s: GnssStatus) { for (k in 0 until s.satelliteCount) { if (s.getCn0DbHz(k) <= 0) continue
            val (sys, dflt) = when (s.getConstellationType(k)) { GnssStatus.CONSTELLATION_GPS -> "GPS" to 1575.42; GnssStatus.CONSTELLATION_GLONASS -> "GLONASS" to 1602.0; GnssStatus.CONSTELLATION_GALILEO -> "Galileo" to 1575.42; GnssStatus.CONSTELLATION_BEIDOU -> "BeiDou" to 1561.098; GnssStatus.CONSTELLATION_QZSS -> "QZSS" to 1575.42; else -> "Satellite" to 1575.42 }
            val f = if (s.hasCarrierFrequencyHz(k)) s.getCarrierFrequencyHz(k) / 1e6 else dflt
            put(Emitter(Kind.SATELLITE, "$sys ${s.getSvid(k)} ${f.roundToInt()}", "$sys ${s.getSvid(k)}", f, 2.0, s.getCn0DbHz(k) - 174.0, "${s.getCn0DbHz(k).roundToInt()} dB-Hz, ${s.getElevationDegrees(k).roundToInt()}° up", s.getAzimuthDegrees(k), s.getElevationDegrees(k), s.usedInFix(k))) } } }
        val l = LocationListener { }; lm.registerGnssStatusCallback(cb, main); lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, l, Looper.getMainLooper())
        stops += { lm.unregisterGnssStatusCallback(cb); lm.removeUpdates(l) }; return null
    }

    companion object {
        private val maker = mapOf(0x004C to "Apple", 0x0006 to "Microsoft", 0x0075 to "Samsung", 0x00E0 to "Google", 0x0087 to "Garmin", 0x0059 to "Nordic", 0x0157 to "Huami", 0x027D to "Huawei", 0x038F to "Xiaomi", 0x01DA to "Logitech", 0x009E to "Bose", 0x012D to "Sony", 0x0171 to "Amazon", 0xFFFF to "Test-code")

        /** Invented neighbourhood for demo mode. */
        fun demo(t: Double): List<Emitter> {
            fun w(n: String, f: Double, b: Double, l: Double, k: Int) = Emitter(Kind.WIFI, "demo$k", n, f, b, l + 1.5 * sin(t / 2 + k), "Channel ${Freq.wifiChannel(f.toInt())}, ${b.toInt()} MHz wide, Wi-Fi 6").also { if (k == 1) { it.metres = 4.3 + .1 * sin(t); it.metresSd = .3 } }
            return listOf(w("Home", 5210.0, 80.0, -48.0, 1), w("Home", 2437.0, 20.0, -44.0, 2), w("Office guest", 2412.0, 20.0, -63.0, 3), w("Workshop", 2462.0, 20.0, -71.0, 4), w("Upstairs", 5530.0, 160.0, -66.0, 5), w("Cafe", 5775.0, 80.0, -78.0, 6), w("Home 6E", 6185.0, 160.0, -59.0, 7), w("Neighbour", 2422.0, 40.0, -80.0, 8),
                Emitter(Kind.BLUETOOTH, "b1", "Headphones", 2441.0, 2.0, -52 + 2 * sin(t), "Sony, accepts connections"), Emitter(Kind.BLUETOOTH, "b2", "Watch", 2441.0, 2.0, -61 + 2 * cos(t), "Garmin, accepts connections"), Emitter(Kind.BLUETOOTH, "b3", "Unnamed device", 2441.0, 2.0, -84.0, "Apple, broadcast only"),
                Emitter(Kind.CELL, "c1", "4G band 3", 1815.0, 20.0, -92.0, "in use, cell 211", used = true), Emitter(Kind.CELL, "c2", "4G band 20", 806.0, 10.0, -101.0, "neighbour, cell 87"), Emitter(Kind.CELL, "c3", "4G band 40", 2340.0, 20.0, -106.0, "neighbour, cell 34"), Emitter(Kind.CELL, "c4", "5G", 3550.0, 100.0, -97.0, "in use, cell 402", used = true)) +
                listOf(listOf("GPS", 5, 38, 62, 41), listOf("GPS", 13, 120, 35, 36), listOf("GPS", 24, 290, 71, 44), listOf("Galileo", 3, 200, 48, 40), listOf("Galileo", 26, 330, 22, 29), listOf("GLONASS", 7, 75, 18, 26), listOf("BeiDou", 30, 160, 60, 38), listOf("BeiDou", 41, 250, 30, 33)).map { (n, id, az, el, cn) -> Emitter(Kind.SATELLITE, "$n$id", "$n $id", if (n == "GLONASS") 1602.0 else if (n == "BeiDou") 1561.1 else if (id == 24) 1176.45 else 1575.42, 2.0, (cn as Int) - 174.0, "$cn dB-Hz, $el° up", (az as Int).toFloat(), (el as Int).toFloat(), cn > 32) }
        }
    }
}

/** One communication part of the phone, in plain words. */
class RadioPart(val name: String, val band: String, val state: String, val on: Boolean, val can: String, val here: String)

object RadioParts {
    @SuppressLint("MissingPermission", "HardwareIds")
    fun list(c: Context): List<RadioPart> = buildList {
        val pm = c.packageManager; fun has(f: String) = pm.hasSystemFeature(f)
        val w = c.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        if (w != null) add(RadioPart("Wi-Fi", "2.4 GHz, 5 GHz" + if (Build.VERSION.SDK_INT >= 30 && w.is6GHzBandSupported) ", 6 GHz" else "", if (w.isWifiEnabled) "On" else "Off", w.isWifiEnabled,
            listOfNotNull(if (Build.VERSION.SDK_INT >= 30) listOf(8 to "Wi-Fi 7", 6 to "Wi-Fi 6", 5 to "Wi-Fi 5").firstOrNull { w.isWifiStandardSupported(it.first) }?.second else null, if (has(PackageManager.FEATURE_WIFI_RTT)) "measures distance by flight time" else null, if (has(PackageManager.FEATURE_WIFI_AWARE)) "talks phone to phone" else null).joinToString(", ").replaceFirstChar { it.uppercase() }, "Spectrum, Find a partner, Behind the wall"))
        val a = (c.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        if (a != null) add(RadioPart("Bluetooth", "2.402 to 2.480 GHz", if (a.isEnabled) "On" else "Off", a.isEnabled, listOfNotNull(if (runCatching { a.isLe2MPhySupported }.getOrDefault(false)) "double speed" else null, if (runCatching { a.isLeCodedPhySupported }.getOrDefault(false)) "long range" else null, if (has("android.hardware.bluetooth_le.channel_sounding")) "channel sounding for distance" else "distance only from strength").joinToString(", ").replaceFirstChar { it.uppercase() }, "Spectrum, Movement, Find a partner, Behind the wall"))
        val cell = has(PackageManager.FEATURE_TELEPHONY); add(RadioPart("Cellular", "0.6 to 3.8 GHz", if (cell) "Present" else "None", cell, "2G to 5G, whatever the network offers. Android shows each cell's channel and strength", "Spectrum"))
        val gps = has(PackageManager.FEATURE_LOCATION_GPS); val lm = c.getSystemService(LocationManager::class.java)
        if (gps) add(RadioPart("Satellite receiver", "1.176 and 1.575 GHz", if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) "On" else "Off", lm.isProviderEnabled(LocationManager.GPS_PROVIDER), "Receives only. " + (lm.gnssHardwareModelName ?: ""), "Spectrum, Altitude"))
        val n = NfcAdapter.getDefaultAdapter(c); add(RadioPart("NFC", "13.56 MHz", if (n == null) "None" else if (n.isEnabled) "On" else "Off", n?.isEnabled == true, "Reaches about 4 cm. It hides its field from apps, so it cannot sense metal", "Not used"))
        val u = has("android.hardware.uwb"); add(RadioPart("Ultra-wideband", "6.5 to 8 GHz", if (u) "Present" else "Not in this phone", u, if (u) "True direction finding" else "Phones that have it can point at each other directly. A future version will use it", "Not used yet"))
        val am = c.getSystemService(AudioManager::class.java); val mics = runCatching { am.microphones.filter { it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_MIC } }.getOrDefault(emptyList())
        add(RadioPart("Speaker and microphones", "20 Hz to 24 kHz", "Present", true, "${if (mics.isEmpty()) "Microphones" else "${mics.size} microphones"}, ${am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE) ?: "48000"} samples a second. Works as sonar", "Movement, Find a partner, Software radio"))
        val h = has(PackageManager.FEATURE_USB_HOST); val um = c.getSystemService(UsbManager::class.java)
        add(RadioPart("USB host port", "Adds 24 MHz to 1.7 GHz", if (!h) "None" else if (um.deviceList.isEmpty()) "Nothing attached" else um.deviceList.values.first().let { it.productName ?: "Device attached" }, h && um.deviceList.isNotEmpty(), "Takes an RTL-SDR receiver, which turns the phone into a true wide-band radio", "Software radio"))
    }

    /** Distance between the two microphones furthest apart along the phone, if the maker says where they are. */
    fun micSpan(c: Context): Double? = runCatching { c.getSystemService(AudioManager::class.java).microphones.map { it.position }.filter { it != android.media.MicrophoneInfo.POSITION_UNKNOWN }.map { it.y.toDouble() }.let { y -> if (y.size < 2) null else (y.max() - y.min()).takeIf { it in .03..(.3) } } }.getOrNull()
}
