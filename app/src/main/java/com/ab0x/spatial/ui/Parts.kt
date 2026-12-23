package com.ab0x.spatial.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ab0x.spatial.device.Demo
import java.util.Locale
import kotlin.math.*

val ink @Composable @ReadOnlyComposable get() = LocalInk.current

fun Double.f(d: Int = 1): String = if (isNaN() || isInfinite()) "–" else String.format(Locale.US, "%.${d}f", this).let { if (it.startsWith("-") && it.drop(1).all { c -> c == '0' || c == '.' }) it.drop(1) else it }.replace('-', '−')
fun Float.f(d: Int = 1) = toDouble().f(d)

@Composable fun Txt(s: String, style: TextStyle = T.body, color: Color = ink.text, m: Modifier = Modifier, lines: Int = Int.MAX_VALUE, align: TextAlign? = null) =
    Text(s, m, color, style = style, maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = align)

/** A sprayed dash: the mark that says which family a thing belongs to. */
@Composable fun PaintMark(c: Color, m: Modifier = Modifier) = Canvas(m) {
    drawRoundRect(c, cornerRadius = CornerRadius(size.minDimension * .35f))
    val r = java.util.Random(3); val o = 3.5.dp.toPx()
    repeat(14) { val s = r.nextFloat(); drawCircle(c.copy(alpha = .55f), .6.dp.toPx() + s * 1.dp.toPx(), Offset(r.nextFloat() * (size.width + 2 * o) - o, r.nextFloat() * (size.height + 2 * o) - o)) }
}

@Composable
fun ToolFrame(title: String, paint: Paint, onBack: () -> Unit, tabs: List<String> = emptyList(), tab: Int = 0, onTab: (Int) -> Unit = {},
              scroll: Boolean = true, action: @Composable RowScope.() -> Unit = {}, body: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(ink.ground).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxWidth().height(60.dp).padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            BackArrow(onBack)
            Txt(title, T.title, m = Modifier.weight(1f), lines = 1)
            if (Demo.on) { Spacer(Modifier.width(8.dp)); DemoTag() }
            action()
        }
        if (tabs.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            tabs.forEachIndexed { i, s ->
                Column(Modifier.width(IntrinsicSize.Max).selectableTab(i == tab) { onTab(i) }.padding(top = 10.dp)) {
                    Txt(s, T.strong, if (i == tab) ink.text else ink.dim, Modifier.padding(bottom = 9.dp), 1)
                    Box(Modifier.fillMaxWidth().height(5.dp)) { if (i == tab) PaintMark(paint.color, Modifier.fillMaxSize()) }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)) {
            body()
            if (scroll) Spacer(Modifier.height(32.dp))
        }
    }
}

private fun Modifier.selectableTab(on: Boolean, f: () -> Unit) = this.selectable(on, role = Role.Tab, onClick = f)

@Composable fun BackArrow(onBack: () -> Unit, c: Color = ink.text) = Box(Modifier.size(56.dp).clip(RoundedCornerShape(28.dp)).clickable(role = Role.Button, onClickLabel = "Back", onClick = onBack).semantics { contentDescription = "Back" }, Alignment.Center) {
    Canvas(Modifier.size(20.dp)) { val w = 2.4.dp.toPx(); val h = size.height
        drawLine(c, Offset(w, h / 2), Offset(size.width, h / 2), w, StrokeCap.Round); drawLine(c, Offset(w, h / 2), Offset(h * .42f, h * .1f), w, StrokeCap.Round); drawLine(c, Offset(w, h / 2), Offset(h * .42f, h * .9f), w, StrokeCap.Round) }
}

@Composable fun DemoTag() = Txt("Demo data", T.small.copy(fontWeight = T.strong.fontWeight), Color(0xFF1B1E21), Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0xFFF7CB15)).padding(horizontal = 8.dp, vertical = 3.dp))

@Composable fun Pad(m: Modifier = Modifier, top: Dp = 20.dp, content: @Composable ColumnScope.() -> Unit) = Column(m.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = top), content = content)

@Composable fun Head(s: String, m: Modifier = Modifier) = Txt(s, T.head, m = m.padding(top = 28.dp, bottom = 10.dp))

@Composable
fun Reading(value: String, unit: String, style: TextStyle = T.hero, color: Color = ink.text, m: Modifier = Modifier) = Row(m, verticalAlignment = Alignment.Bottom) {
    Txt(value, style, color, lines = 1)
    Txt(unit, if (style.fontSize.value > 60) T.mid else T.strong, ink.dim, Modifier.padding(start = 6.dp, bottom = (style.fontSize.value * .13f).dp), 1)
}

class Param(val name: String, val value: String, val note: String? = null)

@Composable
fun Params(list: List<Param>) = Column(Modifier.fillMaxWidth()) {
    list.forEachIndexed { i, p ->
        if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(ink.line.copy(alpha = .55f)))
        Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) { Txt(p.name, T.small, ink.dim); p.note?.let { Txt(it, T.tick, ink.dim) } }
            Txt(p.value, T.data, align = TextAlign.End, m = Modifier.widthIn(max = 210.dp))
        }
    }
}

@Composable
fun Btn(label: String, paint: Paint? = null, m: Modifier = Modifier, on: Boolean = true, go: () -> Unit) {
    val bg = when { !on -> ink.slab; paint != null -> paint.color; else -> ink.raised }
    val fg = when { !on -> ink.dim; paint == null -> ink.text; ink.dark -> Color(0xFF14171A); else -> Color.White }
    Box(m.heightIn(min = 50.dp).clip(RoundedCornerShape(6.dp)).background(bg).clickable(on, role = Role.Button, onClick = go).padding(horizontal = 18.dp, vertical = 10.dp), Alignment.Center) { Txt(label, T.strong, fg, align = TextAlign.Center) }
}

@Composable
fun <X> Pick(items: List<Pair<X, String>>, sel: X, paint: Paint, m: Modifier = Modifier, on: (X) -> Unit) =
    Row(m.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(ink.slab).padding(3.dp)) {
        items.forEach { (k, s) ->
            val a = k == sel
            Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(4.dp)).background(if (a) ink.raised else Color.Transparent).selectable(a, role = Role.RadioButton) { on(k) }.padding(horizontal = 4.dp), Alignment.Center) {
                Txt(s, T.small.copy(fontWeight = if (a) T.strong.fontWeight else T.body.fontWeight), if (a) paint.color else ink.dim, align = TextAlign.Center)
            }
        }
    }

@Composable
fun SwitchRow(title: String, sub: String, on: Boolean, paint: Paint, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().clickable(role = Role.Switch) { set(!on) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) { Txt(title, T.strong); Txt(sub, T.small, ink.dim) }
    Switch(on, set, colors = SwitchDefaults.colors(checkedTrackColor = paint.color, checkedThumbColor = if (ink.dark) Color(0xFF14171A) else Color.White, uncheckedTrackColor = ink.slab))
}

/** A value the person sets: tap to type, or nudge with the buttons. */
@Composable
fun Dial(label: String, value: Double, unit: String, step: Double, dec: Int, min: Double = -1e9, max: Double = 1e9, set: (Double) -> Unit) {
    var edit by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Txt(label, T.body, m = Modifier.weight(1f))
        Nudge("−", "Decrease $label") { set((value - step).coerceIn(min, max)) }
        Box(Modifier.widthIn(min = 92.dp).heightIn(min = 48.dp).clickable(onClickLabel = "Type a value") { edit = true }, Alignment.Center) { Txt("${value.f(dec)} $unit", T.data.copy(fontSize = T.body.fontSize)) }
        Nudge("+", "Increase $label") { set((value + step).coerceIn(min, max)) }
    }
    if (edit) Ask(label, value.f(dec).replace('−', '-'), unit, true, { edit = false }) { s -> s.replace(',', '.').toDoubleOrNull()?.let { set(it.coerceIn(min, max)) }; edit = false }
}

@Composable private fun Nudge(s: String, d: String, go: () -> Unit) = Box(Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).background(ink.slab).clickable(role = Role.Button, onClick = go).semantics { contentDescription = d }, Alignment.Center) { Txt(s, T.mid) }

@Composable
fun Ask(title: String, start: String, unit: String = "", number: Boolean = false, onClose: () -> Unit, done: (String) -> Unit) {
    var s by remember { mutableStateOf(start) }
    AlertDialog(onClose, containerColor = ink.raised, shape = RoundedCornerShape(10.dp), title = { Txt(title, T.head) },
        text = { OutlinedTextField(s, { s = it }, singleLine = true, textStyle = T.body, suffix = { Txt(unit, T.body, ink.dim) }, keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Decimal else KeyboardType.Text)) },
        confirmButton = { TextButton({ done(s) }) { Txt("Set", T.strong) } }, dismissButton = { TextButton(onClose) { Txt("Cancel", T.body, ink.dim) } })
}

@Composable
fun Note(s: String, paint: Paint, m: Modifier = Modifier) = Row(m.fillMaxWidth().height(IntrinsicSize.Min).padding(top = 16.dp)) {
    PaintMark(paint.color, Modifier.padding(vertical = 3.dp).width(4.dp).fillMaxHeight()); Txt(s, T.small, ink.text, Modifier.padding(start = 14.dp))
}

class Line(val y: FloatArray, val c: Color, val name: String = "")

/** Live strip chart. The scale follows the data but never zooms in past [span], so noise stays looking like noise. */
@Composable
fun Graph(lines: List<Line>, unit: String, m: Modifier = Modifier.fillMaxWidth().height(170.dp), span: Float = 1f, dec: Int = 1, zero: Boolean = false, tail: String = "") {
    val tm = rememberTextMeasurer(); val k = ink; val scale = remember { floatArrayOf(Float.NaN, Float.NaN) }
    Canvas(m.clip(RoundedCornerShape(6.dp)).background(k.slab)) {
        val all = lines.filter { it.y.isNotEmpty() }; if (all.isEmpty()) { drawText(tm.measure("Waiting for the sensor", T.small.copy(color = k.dim)), topLeft = Offset(12.dp.toPx(), 12.dp.toPx())); return@Canvas }
        var lo = all.minOf { l -> l.y.min() }; var hi = all.maxOf { l -> l.y.max() }
        if (zero) lo = min(lo, 0f)
        if (hi - lo < span) { val c = if (zero) lo + span / 2 else (hi + lo) / 2; lo = c - span / 2; hi = c + span / 2 }
        val padv = (hi - lo) * .08f; hi += padv; if (!zero) lo -= padv
        if (scale[0].isNaN()) { scale[0] = lo; scale[1] = hi }
        scale[0] += (lo - scale[0]) * if (lo < scale[0]) .6f else .06f; scale[1] += (hi - scale[1]) * if (hi > scale[1]) .6f else .06f
        lo = scale[0]; hi = scale[1]
        val l = 46.dp.toPx(); val r = 10.dp.toPx(); val top = 12.dp.toPx(); val b = 22.dp.toPx()
        val w = size.width - l - r; val h = size.height - top - b
        for (i in 0..3) { val y = top + h * i / 3; drawLine(k.line.copy(alpha = .5f), Offset(l, y), Offset(l + w, y), 1f)
            val s = tm.measure((hi - (hi - lo) * i / 3).f(dec), T.tick.copy(color = k.dim)); drawText(s, topLeft = Offset(l - s.size.width - 6.dp.toPx(), y - s.size.height / 2)) }
        for (g in all) { val p = Path(); val n = g.y.size
            g.y.forEachIndexed { i, v -> val x = l + w * i / max(1, n - 1); val y = (top + h * (1 - (v - lo) / (hi - lo))).coerceIn(top - 2, top + h + 2); if (i == 0) p.moveTo(x, y) else p.lineTo(x, y) }
            drawPath(p, g.c, style = Stroke(1.8.dp.toPx(), join = StrokeJoin.Round, cap = StrokeCap.Round)) }
        var x = l
        for (g in all) if (g.name.isNotEmpty()) { drawCircle(g.c, 3.5.dp.toPx(), Offset(x + 4.dp.toPx(), size.height - 11.dp.toPx())); val s = tm.measure(g.name, T.tick.copy(color = k.text)); drawText(s, topLeft = Offset(x + 11.dp.toPx(), size.height - 11.dp.toPx() - s.size.height / 2)); x += s.size.width + 24.dp.toPx() }
        val u = tm.measure(listOf(unit, tail).filter { it.isNotEmpty() }.joinToString(", "), T.tick.copy(color = k.dim)); drawText(u, topLeft = Offset(size.width - r - u.size.width, size.height - 11.dp.toPx() - u.size.height / 2))
    }
}

/** Survey target: ring, broken cross-hair, centre dot. The app's mark, used wherever something is aimed or located. */
fun DrawScope.target(c: Color, at: Offset, r: Float, w: Float, gap: Float = .45f, reach: Float = 1.5f) {
    drawCircle(c, r, at, style = Stroke(w))
    for (a in 0..3) { val d = Offset(cos(a * PI / 2).toFloat(), sin(a * PI / 2).toFloat()); drawLine(c, at + d * (r * gap), at + d * (r * reach), w, StrokeCap.Round) }
    drawCircle(c, w * .9f, at)
}
