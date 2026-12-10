package com.pebble.battery

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.YearMonth
import kotlin.random.Random

/** Shared building blocks, copied unchanged from Pebble Habits. */
fun Long.c() = Color(this)

/** The one bottom-sheet container every panel uses (same as Pebble's). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PebbleSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(
    onDismissRequest = onDismiss, containerColor = PB.Card, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    shape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp),
) { Column(Modifier.imePadding().padding(horizontal = 20.dp).padding(bottom = 28.dp).verticalScroll(rememberScrollState()), content = content) }


@Composable
fun ThemeTile(th: AppTheme, s: Settings, modifier: Modifier, onClick: () -> Unit) {
    val p = remember(th, s.accent, s.customAccent) { buildPal(th, s.accent, s.customAccent) }
    val on = s.theme == th
    val border by animateColorAsState(if (on) PB.Blue else PB.Hairline, tween(250), label = "thBorder")
    Column(modifier.clip(RoundedCornerShape(22.dp)).border(2.dp, border, RoundedCornerShape(22.dp)).background(PB.Card).bouncy(onClick = onClick).padding(8.dp)) {
        Box(Modifier.fillMaxWidth().height(60.dp).clip(RoundedCornerShape(14.dp)).background(p.bg).padding(8.dp)) {
            Box(Modifier.align(Alignment.TopStart).fillMaxWidth(.6f).height(10.dp).clip(RoundedCornerShape(8.dp)).background(p.card))
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(22.dp).clip(RoundedCornerShape(8.dp)).background(p.card))
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 4.dp).size(14.dp).clip(CircleShape).background(p.accent))
        }
        Text(th.label, Modifier.padding(start = 2.dp, top = 8.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = PB.Ink, maxLines = 1)
    }
}


@Composable
fun AccentRow(s: Settings, onCustom: (() -> Unit)? = null, onPick: (Accent) -> Unit) = Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
    Accent.entries.filter { it != Accent.Custom }.forEach { a ->
        val ring by animateColorAsState(if (s.accent == a) PB.Ink else Color.Transparent, tween(250), label = "ring")
        Box(Modifier.size(42.dp).border(2.5.dp, ring, CircleShape).padding(4.dp).clip(CircleShape).background(Color(a.main)).bouncy { onPick(a) }, contentAlignment = Alignment.Center) {
            if (s.accent == a) Icon(PmIcons.Check, a.label, Modifier.size(18.dp), Color.White)
        }
    }
    if (onCustom != null) {
        // the last circle opens the colour picker: a colour wheel until a custom colour is in use, then that colour
        val on = s.accent == Accent.Custom
        val ring by animateColorAsState(if (on) PB.Ink else Color.Transparent, tween(250), label = "ringCustom")
        val fill = if (on) Modifier.background(Color(s.customAccent)) else Modifier.background(
            androidx.compose.ui.graphics.Brush.sweepGradient(listOf(Color(0xFFE53935), Color(0xFFFDD835), Color(0xFF43A047), Color(0xFF00ACC1), Color(0xFF1E88E5), Color(0xFF8E24AA), Color(0xFFE53935))),
        )
        Box(Modifier.size(42.dp).border(2.5.dp, ring, CircleShape).padding(4.dp).clip(CircleShape).then(fill).bouncy { onCustom() }, contentAlignment = Alignment.Center) {
            Icon(if (on) PmIcons.Check else BIcons.Plus, "Custom colour", Modifier.size(18.dp), Color.White)
        }
    }
}


@Composable
fun Ring(progress: Float, size: androidx.compose.ui.unit.Dp, label: String, stroke: androidx.compose.ui.unit.Dp = 9.dp) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val p by animateFloatAsState(if (shown) progress else 0f, tween(800), label = "ring")
    val track = PB.Chip; val bar = PB.Blue
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val s = Stroke(stroke.toPx(), cap = StrokeCap.Round); val inset = stroke.toPx() / 2
            val a = Size(this.size.width - inset * 2, this.size.height - inset * 2)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), a, style = s)
            if (p > 0f) drawArc(bar, -90f, 360f * p, false, Offset(inset, inset), a, style = s)
        }
        AnimatedContent(label, transitionSpec = { (slideInVertically(tween(300)) { it / 2 } + fadeIn(tween(300))) togetherWith (slideOutVertically(tween(200)) { -it / 2 } + fadeOut(tween(150))) }, label = "ringLabel") {
            Text(it, fontSize = (size.value * 0.24f).sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink)
        }
    }
}


@Composable
fun NavItem(icon: androidx.compose.ui.graphics.vector.ImageVector, desc: String, on: Boolean, width: androidx.compose.ui.unit.Dp = 54.dp, onClick: () -> Unit) {
    val bg by animateColorAsState(if (on) PB.Soft else Color.Transparent, tween(220), label = "navBg")
    val tint by animateColorAsState(if (on) PB.Blue else PB.Muted, tween(220), label = "navTint")
    val pop by animateFloatAsState(if (on) 1.14f else 1f, spring(dampingRatio = 0.4f, stiffness = 400f), label = "navPop")
    Box(Modifier.bouncy(onClick = onClick).size(width = width, height = 46.dp).clip(RoundedCornerShape(23.dp)).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, desc, Modifier.size(24.dp).scale(pop), tint)
    }
}


// ------------------------------------------------------------------ Confetti (when the last habit of today is finished)
@Composable
fun Confetti(trigger: Int) {
    if (trigger == 0) return
    val t = remember(trigger) { Animatable(0f) }
    LaunchedEffect(trigger) { t.snapTo(0f); t.animateTo(1f, tween(1500, easing = LinearEasing)) }
    val cols = PB.Swatches.map { Color(it) }
    val pieces = remember(trigger) { val r = Random(trigger); List(40) { floatArrayOf(r.nextFloat(), r.nextFloat() * 0.25f, (r.nextFloat() - .5f) * 0.4f, r.nextFloat() * 360f, 0.7f + r.nextFloat() * 0.6f) } }
    if (t.value < 1f) Canvas(Modifier.fillMaxSize()) {
        val p = t.value
        pieces.forEachIndexed { i, a ->
            val x = (a[0] + a[2] * p) * size.width; val y = (0.12f + a[1] + p * p * 0.95f * a[4]) * size.height
            rotate(a[3] + p * 540f, Offset(x, y)) { drawRect(cols[i % cols.size].copy(alpha = (1f - p).coerceIn(0f, 1f)), Offset(x - 5.dp.toPx(), y - 8.dp.toPx()), Size(10.dp.toPx(), 16.dp.toPx())) }
        }
    }
}


@Composable
fun EmojiDot(emoji: String, color: Color, size: Int) = Box(Modifier.size(size.dp).clip(CircleShape).background(color.copy(.2f)), contentAlignment = Alignment.Center) { Text(emoji, fontSize = (size * 0.48f).sp) }


@Composable
fun StatBox(label: String, value: String, modifier: Modifier = Modifier, sub: String? = null, subUp: Boolean = true, onClick: (() -> Unit)? = null) =
    Column((if (onClick != null) modifier.clip(RoundedCornerShape(20.dp)).bouncy(onClick = onClick) else modifier.clip(RoundedCornerShape(20.dp))).background(PB.Chip).padding(12.dp)) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink); Text(label, fontSize = 11.sp, color = PB.Muted, maxLines = 1)
        if (sub != null) Text(sub, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (subUp) PB.Green else PB.Danger, modifier = Modifier.padding(top = 3.dp))
    }
