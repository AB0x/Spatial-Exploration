package com.ab0x.spatial.device

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.*
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.aware.*
import android.net.wifi.rtt.*
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.ab0x.spatial.core.*
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.*

class Peer(val id: Int) {
    @Volatile var hello: Hello? = null; @Volatile var seen = 0L; @Volatile var packets = 0; @Volatile var rssi = Double.NaN; @Volatile var raw = 0
    @Volatile var handle: PeerHandle? = null; @Volatile var wifiM = Double.NaN; @Volatile var wifiSd = Double.NaN; @Volatile var wifiAt = 0L; @Volatile var wifiRssi = 0
    @Volatile var soundM = Double.NaN; @Volatile var soundAt = 0L; @Volatile var clear = 0.0; @Volatile var lag = Double.NaN
    @Volatile var gapAt = 0L; @Volatile var lastSeq = -1
    val name get() = hello?.name?.ifEmpty { null } ?: "Phone ${(id and 0xFFFF).toString(16)}"
    val here get() = SystemClock.elapsedRealtime() - seen < 6000
}

/**
 * Two phones finding each other with no pairing, account or network.
 * Bluetooth announces who is here and carries the timing numbers; Wi-Fi Aware and sound measure the distance.
 */
@SuppressLint("MissingPermission")
class PartnerEngine(private val c: Context, private val prefs: Prefs) {
    val me = prefs.num("partnerId", 0.0).toInt().let { v -> if (v != 0) v else java.util.Random().nextInt().also { prefs.put("partnerId", it.toDouble()) } }
    var name = prefs.text("partnerName", Build.MODEL.take(8))
    val peers = ConcurrentHashMap<Int, Peer>()
    @Volatile var blueNote: String? = null; @Volatile var wifiNote = "Off"; @Volatile var soundNote = "Off"
    @Volatile var wantSound = false; @Volatile var quiet = prefs.num("chirpQuiet", 0.0) > 0
    @Volatile var onPacket: ((Peer, Int) -> Unit)? = null
    var atOne = prefs.num("partnerAtOne", -57.0); var soundTrim = prefs.num("soundTrim", 0.0)
    val twoEars get() = mic?.twoEars; val micSource get() = mic?.source ?: "–"
    private val main = Handler(Looper.getMainLooper()); private var on = false
    private var adv: AdvertisingSet? = null; private var advCb: AdvertisingSetCallback? = null; private var scanCb: ScanCallback? = null
    private var aware: WifiAwareSession? = null; private var mic: Mic? = null; private var ranger: SoundRanger? = null; private var clips: List<Clip> = emptyList(); private var soundKey = ""
    private var myGap = 0.0; private var mySeq = 0; private var myGapAt = 0L

    fun nearest() = peers.values.filter { it.here }.maxByOrNull { it.rssi }
    fun rename(n: String) { name = n.trim(); prefs.set("partnerName", name); announce() }

    fun start() { if (on) return; on = true; blueNote = runCatching(::blue).getOrElse { "Bluetooth could not start: ${it.javaClass.simpleName}" }; wifiNote = runCatching(::wifi).getOrElse { "Could not start: ${it.javaClass.simpleName}" }; main.post(beat) }
    fun stop() {
        on = false; main.removeCallbacksAndMessages(null); val a = (c.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        runCatching { advCb?.let { a?.bluetoothLeAdvertiser?.stopAdvertisingSet(it) } }; runCatching { scanCb?.let { a?.bluetoothLeScanner?.stopScan(it) } }; runCatching { aware?.close() }; aware = null; quietDown()
    }

    private val beat = object : Runnable { override fun run() { if (!on) return; runCatching { sound() }; runCatching { rangeWifi() }; main.postDelayed(this, 650 + (Math.random() * 300).toLong()) } }

    // ---- Bluetooth: presence, strength, and the back channel for sound timing ----
    private fun data() = AdvertiseData.Builder().setIncludeDeviceName(false).addManufacturerData(0xFFFF, Hello(me, name, wantSound, quiet, 1, mySeq, myGap).bytes()).build()
    fun announce() { runCatching { adv?.setAdvertisingData(data()) } }
    private fun blue(): String? {
        val a = (c.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter ?: return "This phone has no Bluetooth"; if (!a.isEnabled) return "Turn Bluetooth on"; if (Perms.blue.any { !c.granted(it) }) return "Allow nearby devices"
        val s = a.bluetoothLeScanner ?: return "Bluetooth is not ready"; val v = a.bluetoothLeAdvertiser ?: return "This phone can listen but not announce itself"
        scanCb = object : ScanCallback() { override fun onScanResult(t: Int, r: ScanResult) { val h = r.scanRecord?.getManufacturerSpecificData(0xFFFF)?.let(Hello::read) ?: return; if (h.id == me) return
            val p = peers.getOrPut(h.id) { Peer(h.id) }; val now = SystemClock.elapsedRealtime(); p.rssi = if (p.rssi.isNaN() || now - p.seen > 5000) r.rssi.toDouble() else p.rssi + (r.rssi - p.rssi) * .15; p.raw = r.rssi; p.packets++; p.seen = now
            if (h.seq != p.lastSeq) { p.lastSeq = h.seq; p.gapAt = now; p.hello = h; pair(p) }; p.hello = h; onPacket?.invoke(p, r.rssi) }
            override fun onScanFailed(e: Int) { blueNote = "Android refused the scan (code $e). Wait half a minute and reopen." } }
        s.startScan(listOf(ScanFilter.Builder().setManufacturerData(0xFFFF, "SX".toByteArray(), byteArrayOf(-1, -1)).build()), ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCb)
        advCb = object : AdvertisingSetCallback() { override fun onAdvertisingSetStarted(x: AdvertisingSet?, tx: Int, st: Int) { adv = x; if (st != ADVERTISE_SUCCESS) blueNote = "This phone could not announce itself (code $st)" } }
        v.startAdvertisingSet(AdvertisingSetParameters.Builder().setLegacyMode(true).setConnectable(false).setScannable(false).setInterval(160).setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH).build(), data(), null, null, null, advCb)
        return null
    }

    // ---- Wi-Fi: flight time of radio, no router involved ----
    private fun wifi(): String {
        if (!c.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE) || !c.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT)) return "This phone cannot range over Wi-Fi"
        val m = c.getSystemService(WifiAwareManager::class.java) ?: return "Not available"; if (!m.isAvailable) return "Turn Wi-Fi and location on"
        val id = ByteBuffer.allocate(4).putInt(me).array(); val svc = "ab0x-spatial"
        m.attach(object : AttachCallback() {
            override fun onAttachFailed() { wifiNote = "Android would not start it" }
            override fun onAttached(s: WifiAwareSession) { if (!on) { s.close(); return }; aware = s; wifiNote = "Looking for the partner"
                runCatching {
                    s.publish(PublishConfig.Builder().setServiceName(svc).setServiceSpecificInfo(id).setRangingEnabled(true).build(), object : DiscoverySessionCallback() {}, main)
                    s.subscribe(SubscribeConfig.Builder().setServiceName(svc).build(), object : DiscoverySessionCallback() { override fun onServiceDiscovered(h: PeerHandle, info: ByteArray?, f: MutableList<ByteArray>?) { if (info?.size == 4) { val p = peers.getOrPut(ByteBuffer.wrap(info).int) { Peer(ByteBuffer.wrap(info).int) }; p.handle = h; wifiNote = "Linked" } } }, main)
                }.onFailure { wifiNote = "Refused: ${it.javaClass.simpleName}" } }
        }, main); return "Starting"
    }
    private fun rangeWifi() {
        val p = nearest() ?: return; val h = p.handle ?: return; val m = c.getSystemService(WifiRttManager::class.java) ?: return; if (!m.isAvailable) return
        m.startRanging(RangingRequest.Builder().addWifiAwarePeer(h).build(), c.mainExecutor, object : RangingResultCallback() { override fun onRangingFailure(code: Int) { wifiNote = "Linked, but ranging failed (code $code)" }
            override fun onRangingResults(l: MutableList<RangingResult>) { val r = l.firstOrNull { it.status == RangingResult.STATUS_SUCCESS } ?: return; val d = r.distanceMm / 1000.0; p.wifiM = if (p.wifiM.isNaN() || abs(p.wifiM - d) > 3) d else p.wifiM + (d - p.wifiM) * .35; p.wifiSd = r.distanceStdDevMm / 1000.0; p.wifiAt = SystemClock.elapsedRealtime(); p.wifiRssi = r.rssi; wifiNote = "Measuring" } })
    }

    // ---- Sound: chirps both ways ----
    private fun quietDown() { mic?.stop(); mic = null; ranger = null; clips.forEach { it.release() }; clips = emptyList(); soundKey = "" }
    private fun sound() {
        val p = nearest(); val h = p?.hello; val theirs = h?.sound == true
        if (p == null || h == null || (!wantSound && !theirs)) { if (soundKey.isNotEmpty()) quietDown(); soundNote = if (wantSound) "Waiting for a partner" else "Off"; return }
        if (!c.granted(Manifest.permission.RECORD_AUDIO)) { soundNote = "Partner wants to use sound. Allow the microphone"; return }
        val leader = Integer.compareUnsigned(me, p.id) < 0; val q = when { wantSound && theirs -> if (leader) quiet else h.quiet; wantSound -> quiet; else -> h.quiet }
        val key = "${p.id} $leader $q"; if (key == soundKey) return
        quietDown(); soundKey = key; soundNote = if (leader) "Leading the chirps" else "Answering the chirps"
        val r = SoundRanger(RATE, leader, q); val cl = listOf(Clip(r.up.wave, .8f), Clip(r.down.wave, .8f)); ranger = r; clips = cl; var last = 0
        mic = Mic(c, Chirp.HOP, true) { x, y -> when (r.feed(x, y)) { SoundRanger.Act.PLAY_UP -> cl[0].play(); SoundRanger.Act.PLAY_DOWN -> cl[1].play(); else -> {} }
            if (r.seq != last) { last = r.seq; myGap = r.gap; mySeq = r.seq; myGapAt = SystemClock.elapsedRealtime(); p.lag = r.lag; p.clear = r.clear; announce(); pair(p) } }.also { it.start() }
    }
    /** Both phones have now timed the same pair of chirps: the difference is the flight there and back. */
    private fun pair(p: Peer) {
        val h = p.hello ?: return; if (myGap == 0.0 || h.gap == 0.0 || abs(myGapAt - p.gapAt) > 1700 || max(myGapAt, p.gapAt) < p.soundAt + 200) return
        val leader = Integer.compareUnsigned(me, p.id) < 0; val d = SoundRanger.metres(if (leader) myGap else h.gap, if (leader) h.gap else myGap, RATE, Air.soundSpeed(prefs.num("lastAir", 22.0))) + soundTrim
        if (d in -.3..40.0) { p.soundM = max(0.0, d); p.soundAt = SystemClock.elapsedRealtime() }
    }

    fun sources(p: Peer): List<RangeSource> { val t = SystemClock.elapsedRealtime(); return buildList {
        if (!p.rssi.isNaN()) Path.metres(p.rssi, atOne).let { add(RangeSource("Bluetooth strength", it, .4 + it * .45)) }
        if (t - p.wifiAt < 5000 && !p.wifiM.isNaN()) add(RangeSource("Wi-Fi flight time", max(0.0, p.wifiM), max(.8, p.wifiSd)))
        if (t - p.soundAt < 6000 && !p.soundM.isNaN()) add(RangeSource("Sound", p.soundM, .08))
    } }
}
