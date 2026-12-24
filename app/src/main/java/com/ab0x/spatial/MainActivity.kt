package com.ab0x.spatial

import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import com.ab0x.spatial.device.Demo
import com.ab0x.spatial.device.Prefs
import com.ab0x.spatial.ui.*

/** Lets a tool borrow the volume keys, so the phone can be gripped like a pen. */
object Keys { var hold: ((Boolean) -> Unit)? = null }

class MainActivity : ComponentActivity() {
    private var screen by mutableStateOf(Screen.HOME)
    private var tab = 0
    private var sub = 0

    override fun onCreate(b: Bundle?) {
        super.onCreate(b); enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        intent.getStringExtra("screen")?.let { s -> screen = Screen.entries.firstOrNull { it.name.equals(s, true) } ?: Screen.HOME }
        tab = intent.getIntExtra("tab", 0); sub = intent.getIntExtra("sub", 0); Demo.on = intent.getBooleanExtra("demo", false); Demo.rehearse = intent.getBooleanExtra("rehearse", false)
        val prefs = Prefs(this)
        setContent {
            SpatialTheme {
                AnimatedContent(screen, transitionSpec = {
                    val into = if (targetState == Screen.HOME) -1 else 1
                    (slideInHorizontally(tween(220)) { it / 8 * into } + fadeIn(tween(180))) togetherWith fadeOut(tween(90))
                }, label = "screen") { s ->
                    val home = { tab = 0; screen = Screen.HOME }
                    when (s) {
                        Screen.HOME -> Home { tab = 0; screen = it }
                        Screen.DISTANCE -> DistanceScreen(prefs, tab, home)
                        Screen.ALTITUDE -> AltitudeScreen(prefs, tab, home)
                        Screen.TEMPERATURE -> TemperatureScreen(prefs, tab, home)
                        Screen.METAL -> MetalScreen(prefs, tab, home)
                        Screen.WIRE -> WireScreen(prefs, tab, home)
                        Screen.MATERIAL -> MaterialScreen(prefs, tab, home)
                        Screen.MAP -> MapScreen(prefs, tab, home) { screen = Screen.CAPTURES }
                        Screen.DRAW -> DrawScreen(prefs, tab, home) { screen = Screen.CAPTURES }
                        Screen.CAPTURES -> CapturesScreen(tab == 1, home)
                        Screen.SENSORS -> SensorsScreen(tab, home)
                        Screen.PARTNER -> PartnerScreen(prefs, tab, home)
                        Screen.MOVEMENT -> MovementScreen(prefs, tab, home)
                        Screen.WALL -> WallScreen(prefs, tab, home)
                        Screen.SPECTRUM -> SpectrumScreen(tab, home, sub)
                        Screen.RADIO -> RadioScreen(prefs, tab, home)
                        Screen.RADIOS -> RadiosScreen(home)
                        Screen.REPORT -> ReportScreen(home)
                    }
                }
            }
        }
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        val h = Keys.hold
        if (h != null && (e.keyCode == KeyEvent.KEYCODE_VOLUME_UP || e.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (e.repeatCount == 0) h(e.action == KeyEvent.ACTION_DOWN); return true
        }
        return super.dispatchKeyEvent(e)
    }
}
