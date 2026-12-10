package com.pebble.battery

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.roundToInt

/** Colours to start from. */
private val QUICK = listOf(0xFFE53935L, 0xFFFB8C00L, 0xFFFDD835L, 0xFF43A047L, 0xFF00ACC1L, 0xFF1E88E5L, 0xFF5E35B1L, 0xFFD81B60L, 0xFF6D4C41L, 0xFF546E7AL)

/**
 * Pick any accent colour: hue, saturation and brightness bars, a hex box and some starting colours. The preview shows the colour as it will be used. On a theme where
 * the chosen colour would hardly show against the cards (pale yellow on white) it is shifted a little, and the preview says so ([CoreColor.fit]).
 */
@Composable
fun CustomColorSheet(onDismiss: () -> Unit) {
    val start = Hub.settings.customAccent
    val first = remember { CoreColor.toHsv(start) }
    var h by remember { mutableFloatStateOf(first.h) }
    var s by remember { mutableFloatStateOf(first.s) }
    var v by remember { mutableFloatStateOf(first.v) }
    var hex by remember { mutableStateOf(CoreColor.toHex(start)) }
    val dark = LocalPal.current.dark
    val picked = CoreColor.fromHsv(h, s, v)
    val used = CoreColor.fit(picked, dark)

    fun set(nh: Float, ns: Float, nv: Float) { h = nh; s = ns; v = nv; hex = CoreColor.toHex(CoreColor.fromHsv(nh, ns, nv)) }

    PebbleSheet(onDismiss) {
        PanelTitle("Custom colour", "Any colour you like, for the whole app")
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(PB.Chip).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(56.dp).clip(CircleShape).background(Color(used)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(CoreColor.toHex(picked), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, style = Pnum)
                Text(
                    if (used != picked) "Made a little " + (if (dark) "lighter" else "darker") + " so it stays readable on this theme" else "This is how it looks on your theme",
                    fontSize = 12.sp, color = PB.Muted, lineHeight = 16.sp,
                )
            }
            Box(Modifier.clip(RoundedCornerShape(50)).background(Color(used)).padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text("Button", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (CoreColor.luminance(used) > .4) Color(0xFF151515) else Color.White)
            }
        }
        Spacer(Modifier.height(16.dp))
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            ChannelBar("Hue", h / 360f, Brush.horizontalGradient(listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map { Color(CoreColor.fromHsv(it, 1f, 1f)) })) { set(it * 360f, s, v) }
            ChannelBar("Saturation", s, Brush.horizontalGradient(listOf(Color(CoreColor.fromHsv(h, 0f, v)), Color(CoreColor.fromHsv(h, 1f, v))))) { set(h, it, v) }
            ChannelBar("Brightness", v, Brush.horizontalGradient(listOf(Color.Black, Color(CoreColor.fromHsv(h, s, 1f))))) { set(h, s, it) }
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(20.dp)).background(PB.Chip).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Hex", color = PB.Muted, fontSize = 14.sp, modifier = Modifier.padding(end = 12.dp))
            BasicTextField(
                hex,
                { t ->
                    hex = t.take(7)
                    CoreColor.parseHex(t)?.let { c -> val z = CoreColor.toHsv(c); h = z.h; s = z.s; v = z.v }
                },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                textStyle = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, fontFeatureSettings = "pnum"), cursorBrush = SolidColor(PB.Blue), modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            QUICK.forEach { c ->
                Box(Modifier.size(34.dp).clip(CircleShape).background(Color(c)).bouncy { val z = CoreColor.toHsv(c); set(z.h, z.s, z.v) })
            }
        }
        Spacer(Modifier.height(18.dp))
        BigButton("Use this colour", Modifier.fillMaxWidth(), enabled = CoreColor.parseHex(hex) != null) {
            Hub.update { it.copy(accent = Accent.Custom, customAccent = picked) }
            onDismiss()
        }
    }
}

/** A bar painted with [brush] that you tap or drag along. [value] and what it reports are 0 to 1. */
@Composable
private fun ChannelBar(label: String, value: Float, brush: Brush, onChange: (Float) -> Unit) {
    var w by remember { mutableFloatStateOf(1f) }
    val push by rememberUpdatedState(onChange)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontSize = 13.sp, color = PB.Muted, fontWeight = FontWeight.Bold)
        Box(
            Modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(17.dp)).background(brush)
                .onSizeChanged { w = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(Unit) { detectTapGestures { push((it.x / w).coerceIn(0f, 1f)) } }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(onDragStart = { push((it.x / w).coerceIn(0f, 1f)) }) { change, _ ->
                        change.consume(); push((change.position.x / w).coerceIn(0f, 1f))
                    }
                },
        ) {
            Box(
                Modifier.offset { IntOffset((value * w - 15.dp.toPx()).roundToInt().coerceIn(0, max(0, (w - 30.dp.toPx()).roundToInt())), 2.dp.roundToPx()) }
                    .size(30.dp).border(3.dp, Color.White, CircleShape).padding(3.dp).border(1.dp, Color.Black.copy(alpha = .3f), CircleShape),
            )
        }
    }
}
