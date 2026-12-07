package com.pebble.battery

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import kotlinx.coroutines.delay
import kotlin.math.sin

/** The Pebble mark, drawn from the app icon's own layers so the launcher, splash, setup and About always match. */
@Composable
fun PebbleMark(size: Dp, modifier: Modifier = Modifier) = Box(modifier.size(size).clip(RoundedCornerShape(size * 0.27f))) {
    Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.fillMaxSize())
    Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize())
}

private val SplashBrush = Brush.verticalGradient(listOf(Color(0xFF27401A), Color(0xFF3B5A24), Color(0xFF4C6B2F)))

/**
 * Opening animation, same choreography as PackageMe's: the squircle springs in, the pebble pops up, a light sweep crosses it, a ripple
 * ring pulses out, the wordmark rises and three dots breathe while the app finishes starting. The backdrop matches the system splash
 * (deep sage), so launch is one continuous movement. It fades and zooms away, and it is never shorter than the animation needs.
 */
@Composable
fun SplashOverlay(onFinished: () -> Unit) {
    var show by remember { mutableStateOf(true) }
    val smooth = LocalSmooth.current
    LaunchedEffect(Unit) { delay(if (smooth) 1900L else 600L); show = false; delay(450); onFinished() }
    AnimatedVisibility(show, exit = fadeOut(tween(420)) + scaleOut(tween(420), targetScale = 1.12f)) { SplashContent() }
}

@Composable
private fun SplashContent() {
    var tileGo by remember { mutableStateOf(false) }
    var glyphGo by remember { mutableStateOf(false) }
    var wordGo by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { tileGo = true; delay(260); glyphGo = true; delay(420); wordGo = true }
    val tile by animateFloatAsState(if (tileGo) 1f else 0.5f, spring(dampingRatio = 0.5f, stiffness = 240f), label = "tile")
    val tileA by animateFloatAsState(if (tileGo) 1f else 0f, tween(260), label = "tileA")
    val glyph by animateFloatAsState(if (glyphGo) 1f else 0f, spring(dampingRatio = 0.42f, stiffness = 200f), label = "glyph")
    val word by animateFloatAsState(if (wordGo) 1f else 0f, tween(520), label = "word")
    val inf = rememberInfiniteTransition(label = "splash")
    val sweep by inf.animateFloat(-0.6f, 1.6f, infiniteRepeatable(tween(1700, delayMillis = 600, easing = LinearEasing), RepeatMode.Restart), label = "sweep")
    val ring by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing), RepeatMode.Restart), label = "ring")
    val dots by inf.animateFloat(0f, 3f, infiniteRepeatable(tween(1200, easing = LinearEasing), RepeatMode.Restart), label = "dots")

    Box(Modifier.fillMaxSize().background(SplashBrush).pointerInput(Unit) {}, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(180.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val r = size.minDimension / 2 * (0.62f + ring * 0.38f)
                    drawCircle(Color.White.copy(alpha = (1f - ring) * 0.28f * tileA), r, style = Stroke(3.dp.toPx()))
                }
                Box(
                    Modifier.size(124.dp).graphicsLayer { scaleX = tile; scaleY = tile; alpha = tileA }
                        .shadow(22.dp, RoundedCornerShape(34.dp), ambientColor = Color(0xFF9BD05F), spotColor = Color(0xFF9BD05F))
                        .clip(RoundedCornerShape(34.dp))
                        .drawWithContent {
                            drawContent()
                            val x = size.width * sweep
                            drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(.32f), Color.Transparent), Offset(x - size.width * .25f, 0f), Offset(x + size.width * .25f, size.height)))
                        },
                ) {
                    Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.fillMaxSize())
                    Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize().graphicsLayer { scaleX = glyph; scaleY = glyph; alpha = glyph.coerceIn(0f, 1f) })
                }
            }
            Row(Modifier.graphicsLayer { alpha = word; translationY = (1f - word) * 34f }, verticalAlignment = Alignment.Bottom) {
                Text("Battery", color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Black, letterSpacing = (-1.6).sp)
                Box(Modifier.padding(start = 3.dp, bottom = 9.dp).size(11.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF9BD05F)))
            }
            Spacer(Modifier.height(30.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.graphicsLayer { alpha = word }) {
                repeat(3) { i ->
                    val a = (sin((dots - i) / 3f * 2f * Math.PI.toFloat()) * .5f + .5f)
                    Box(Modifier.size(8.dp).graphicsLayer { scaleX = .6f + .4f * a; scaleY = .6f + .4f * a; alpha = .35f + .65f * a }.clip(CircleShape).background(Color.White))
                }
            }
        }
    }
}
