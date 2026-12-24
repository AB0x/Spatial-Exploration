package com.ab0x.spatial.device

import android.content.Context
import android.hardware.Sensor
import android.hardware.camera2.CameraCharacteristics as CC
import android.hardware.camera2.CameraManager
import android.os.Build
import java.util.Locale

/** Everything this phone admits to having. Written so a new model can be supported from one shared text file. */
object Report {
    class Group(val title: String, val rows: List<Pair<String, String>>)

    private val calib = mapOf(0 to "uncalibrated", 1 to "approximate", 2 to "calibrated")
    private val levels = mapOf(0 to "limited", 1 to "full", 2 to "legacy", 3 to "level 3", 4 to "external")
    private val hunt = Regex("laser|tof|ldaf|rang(e|ing)find|depth|distance|proximity", RegexOption.IGNORE_CASE)

    fun build(c: Context): List<Group> = buildList {
        add(Group("Phone", listOf("Model" to "${Build.MANUFACTURER} ${Build.MODEL}", "Codename" to Build.DEVICE, "Chip" to if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL else Build.HARDWARE, "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")))
        add(Group("Radios", runCatching { RadioParts.list(c).map { it.name to "${it.band}. ${it.state}. ${it.can}" } }.getOrDefault(emptyList())))
        val cm = c.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val ids = runCatching { cm.cameraIdList.toList() }.getOrDefault(emptyList())
        val seen = LinkedHashSet<String>()
        for (id in ids) runCatching {
            val k = cm.getCameraCharacteristics(id); val back = k[CC.LENS_FACING] == CC.LENS_FACING_BACK
            val near = k[CC.LENS_INFO_MINIMUM_FOCUS_DISTANCE] ?: 0f; val hyper = k[CC.LENS_INFO_HYPERFOCAL_DISTANCE] ?: 0f
            add(Group("Camera $id, ${if (back) "back" else "front"}", listOf(
                "Focus scale" to (calib[k[CC.LENS_INFO_FOCUS_DISTANCE_CALIBRATION]] ?: "not given"),
                "Nearest focus" to if (near > 0) String.format(Locale.US, "%.0f mm", 1000 / near) else "fixed",
                "Hyperfocal distance" to if (hyper > 0) String.format(Locale.US, "%.1f m", 1 / hyper) else "not given",
                "Depth output" to if (k[CC.REQUEST_AVAILABLE_CAPABILITIES]?.contains(CC.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT) == true) "yes" else "no",
                "Hardware level" to (levels[k[CC.INFO_SUPPORTED_HARDWARE_LEVEL]] ?: "?"),
                "Lens" to (k[CC.LENS_INFO_AVAILABLE_FOCAL_LENGTHS]?.joinToString { "$it mm" } ?: "?"))))
            (k.keys.map { it.name } + k.availableCaptureResultKeys.map { it.name } + k.availableCaptureRequestKeys.map { it.name }).filterTo(seen) { hunt.containsMatchIn(it) }
        }
        val sensorHits = Hub.all(c).filter { hunt.containsMatchIn(it.name) || hunt.containsMatchIn(it.stringType) }.map { it.name }
        add(Group("Laser and depth traces", (sensorHits.map { it to "sensor" } + seen.map { it.removePrefix("android.") to "camera key" }).ifEmpty { listOf("Nothing published" to "") }))
        add(Group("Sensors", Hub.all(c).sortedBy { it.type }.map { it.name to detail(it) }))
    }

    fun detail(s: Sensor) = "${s.stringType.substringAfterLast('.')}, ${s.vendor}, " + (if (s.minDelay > 0) "${1_000_000 / s.minDelay} Hz, " else "") + String.format(Locale.US, "step %.3g, max %.4g", s.resolution, s.maximumRange)

    fun text(g: List<Group>) = "Spatial Exploration phone report\n\n" + g.joinToString("\n\n") { x -> x.title + "\n" + x.rows.joinToString("\n") { "  ${it.first}: ${it.second}" } }
}
