package com.ab0x.spatial.device

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.ab0x.spatial.core.Sample
import com.ab0x.spatial.core.Scene
import com.ab0x.spatial.core.ThermalModel
import java.io.File

class Prefs(c: Context) {
    private val p = c.getSharedPreferences("spatial", Context.MODE_PRIVATE)
    fun num(k: String, d: Double) = p.getString(k, null)?.toDoubleOrNull() ?: d
    fun put(k: String, v: Double?) = p.edit().apply { if (v == null) remove(k) else putString(k, v.toString()) }.apply()
    fun text(k: String, d: String = "") = p.getString(k, d) ?: d
    fun set(k: String, v: String) = p.edit().putString(k, v).apply()

    var taps: List<Sample>
        get() = text("taps").lines().mapNotNull { l -> l.split('|').takeIf { it.size == 2 }?.let { Sample(it[0], it[1].split(',').map(String::toDouble).toDoubleArray()) } }
        set(v) = set("taps", v.joinToString("\n") { "${it.label.replace('|', ' ')}|${it.v.joinToString(",")}" })
    var heat: List<ThermalModel.Ref>
        get() = text("heat").lines().mapNotNull { l -> l.split(',').mapNotNull(String::toDoubleOrNull).takeIf { it.size == 3 }?.let { ThermalModel.Ref(it[0], it[1], it[2]) } }
        set(v) = set("heat", v.joinToString("\n") { "${it.edge},${it.core},${it.truth}" })
}

object Captures {
    private fun dir(c: Context) = File(c.filesDir, "captures").apply { mkdirs() }
    fun list(c: Context): List<File> = dir(c).listFiles { f -> f.extension == "spx" }?.sortedByDescending { it.lastModified() } ?: emptyList()
    fun load(f: File) = Scene.read(f.readText())
    private fun clean(n: String) = n.trim().replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim('.', ' ').ifEmpty { "Capture" }.take(60)
    private fun free(c: Context, name: String): File { val n = clean(name); var f = File(dir(c), "$n.spx"); var i = 2; while (f.exists()) f = File(dir(c), "$n ${i++}.spx"); return f }
    fun save(c: Context, name: String, s: Scene): File = free(c, name).apply { writeText(s.write()) }
    fun rename(c: Context, f: File, name: String): File { if (clean(name) == f.nameWithoutExtension) return f; val to = free(c, name); return if (f.renameTo(to)) to else f }

    fun share(c: Context, name: String, mime: String, bytes: ByteArray) {
        val f = File(File(c.cacheDir, "share").apply { mkdirs() }, name).apply { writeBytes(bytes) }
        val uri = FileProvider.getUriForFile(c, "com.ab0x.spatial.files", f)
        val i = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = android.content.ClipData.newRawUri(name, uri)
        c.startActivity(Intent.createChooser(i, name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun download(c: Context, name: String, mime: String, bytes: ByteArray): Boolean = runCatching {
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Spatial Exploration")
        }
        val uri = c.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
        c.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
    }.isSuccess
}
