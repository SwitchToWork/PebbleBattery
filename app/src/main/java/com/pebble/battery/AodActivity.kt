package com.pebble.battery

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.delay
import kotlin.random.Random

/**
 * What the always-on screen looks like. [scale] shrinks everything, so the Always-on page can show a small preview of the real thing.
 * Text is white on black (the one place the app does not follow the theme: black pixels are off on an OLED screen).
 */
@Composable
fun AodFace(style: Int, level: Int, charging: Boolean, watts: Double, temp: String, scale: Float = 1f, modifier: Modifier = Modifier) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(10_000); now = System.currentTimeMillis() } }
    val line = (if (charging) "⚡ " else "") + "$level%" + (if (charging && watts > 0.05) " · " + fmtW(watts) else "") + " · $temp"
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        when (style) {
            1 -> {
                Box(Modifier.size((220 * scale).dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val sw = 12.dp.toPx() * scale; val inset = sw / 2; val a = Size(size.width - sw, size.height - sw)
                        drawArc(Color(0x33FFFFFF), 0f, 360f, false, Offset(inset, inset), a, style = Stroke(sw, cap = StrokeCap.Round))
                        drawArc(Color.White, -90f, 360f * level / 100f, false, Offset(inset, inset), a, style = Stroke(sw, cap = StrokeCap.Round))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$level%", fontSize = (52 * scale).sp, fontWeight = FontWeight.Light, color = Color.White, style = Pnum)
                        Text(clockText(now), fontSize = (16 * scale).sp, color = Color(0xB3FFFFFF))
                    }
                }
                Text(line.substringAfter(" · ", ""), fontSize = (14 * scale).sp, color = Color(0x99FFFFFF), modifier = Modifier.padding(top = (14 * scale).dp))
            }
            2 -> {
                Text(clockText(now), fontSize = (18 * scale).sp, color = Color(0xB3FFFFFF))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$level", fontSize = (150 * scale).sp, fontWeight = FontWeight.Light, color = Color.White, style = Pnum, lineHeight = (150 * scale).sp)
                    Text("%", fontSize = (36 * scale).sp, color = Color(0xB3FFFFFF), modifier = Modifier.padding(bottom = (22 * scale).dp))
                }
                Text(line.substringAfter(" · ", ""), fontSize = (14 * scale).sp, color = Color(0x99FFFFFF))
            }
            else -> {
                Text(clockText(now), fontSize = (84 * scale).sp, fontWeight = FontWeight.Light, color = Color.White, style = Pnum)
                Text(dayText(now), fontSize = (18 * scale).sp, color = Color(0xB3FFFFFF), modifier = Modifier.padding(top = (2 * scale).dp))
                Text(line, fontSize = (17 * scale).sp, fontWeight = FontWeight.Medium, color = Color.White, modifier = Modifier.padding(top = (18 * scale).dp), textAlign = TextAlign.Center, style = Pnum)
            }
        }
    }
}

class AodActivity : ComponentActivity() {
    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // minSdk is 26, where the two flags are the only way
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) } else { window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON) }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply { hide(WindowInsetsCompat.Type.systemBars()); systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        val auto = intent.getBooleanExtra("auto", false)
        Aod.showing = true
        setContent { PebbleTheme(Hub.settings) { Screen(auto) } }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent) }

    override fun onDestroy() { Aod.showing = false; super.onDestroy() }

    private fun brightness(v: Float) { try { window.attributes = window.attributes.apply { screenBrightness = v } } catch (e: Exception) { } }

    @Composable
    private fun Screen(auto: Boolean) {
        val s = Hub.settings; val c = Hub.cur
        var dimmed by remember { mutableStateOf(false) }
        var shift by remember { mutableStateOf(Offset.Zero) }
        val a by animateFloatAsState(if (dimmed && s.aodDim) 0.4f else 1f, tween(1200), label = "dim")
        // touch wakes it up again for ten seconds
        var touches by remember { mutableIntStateOf(0) }
        LaunchedEffect(touches, s.aodDim) { dimmed = false; brightness(-1f); if (s.aodDim) { delay(10_000); dimmed = true; brightness(0.02f) } }
        LaunchedEffect(s.aodShift) { while (s.aodShift) { delay(60_000); shift = Offset(Random.nextInt(-14, 15).toFloat(), Random.nextInt(-24, 25).toFloat()) } }
        // opened by itself while charging: go away when unplugged
        LaunchedEffect(c?.plugged) { if (auto && c != null && !c.plugged) finish() }
        DisposableEffect(Unit) { onDispose { brightness(-1f) } }
        Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { Aod.closedByUser(); finish() } }, contentAlignment = Alignment.Center) {
            Column(Modifier.alpha(a).offset(shift.x.dp, shift.y.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                AodFace(s.aodStyle, c?.level ?: 0, c?.let { it.plugged && it.status != STATUS_FULL } ?: false, c?.watts ?: 0.0, c?.let { fmtTemp(it.tenthC, s.tempF) } ?: "")
                if (s.aodNotifs) {
                    val icons = NotifBridge.icons
                    if (icons.isNotEmpty()) Row(Modifier.padding(top = 28.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        icons.forEach { n -> n.bitmap?.let { Image(it.asImageBitmap(), null, Modifier.size(24.dp), colorFilter = ColorFilter.tint(Color.White)) } }
                    }
                }
                if (s.aodMedia) {
                    val m = NotifBridge.media
                    if (m != null && m.title.isNotBlank()) Column(Modifier.padding(top = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(m.title + if (m.artist.isNotBlank()) " · " + m.artist else "", fontSize = 14.sp, color = Color(0xB3FFFFFF), maxLines = 1)
                        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                            val none = remember { MutableInteractionSource() }
                            Icon(BIcons.Prev, "Previous", Modifier.size(26.dp).clickable(none, null) { touches++; NotifBridge.mediaControl(0) }, Color.White)
                            Icon(if (m.playing) BIcons.Pause else BIcons.Play, if (m.playing) "Pause" else "Play", Modifier.size(32.dp).clickable(none, null) { touches++; NotifBridge.mediaControl(1) }, Color.White)
                            Icon(BIcons.Next, "Next", Modifier.size(26.dp).clickable(none, null) { touches++; NotifBridge.mediaControl(2) }, Color.White)
                        }
                    }
                }
            }
        }
    }
}

/** Opens the always-on screen by hand, or by itself while charging (when the person allowed it). */
object Aod {
    @Volatile internal var showing = false
    private var screenOn = true
    private var suppressed = false
    private val main = Handler(Looper.getMainLooper())

    private fun plugged(ctx: Context): Boolean = try {
        (ctx.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
    } catch (e: Exception) { false }

    fun onScreen(ctx: Context, on: Boolean) {
        screenOn = on
        if (!on) maybeAuto(ctx)
    }

    fun onPower(ctx: Context, plugged: Boolean) {
        suppressed = false
        if (plugged && !screenOn) maybeAuto(ctx)
    }

    internal fun closedByUser() { suppressed = true }

    private fun maybeAuto(ctx: Context) {
        val app = ctx.applicationContext
        if (!Hub.settings.aodOn || showing || suppressed) return
        main.postDelayed({
            // the screen must still be off, the phone still charging, and the permission still there (Android blocks background launches without it)
            if (!screenOn && !showing && !suppressed && plugged(app) && Hub.settings.aodOn && Overlay.canDraw(app)) launch(app, true)
        }, 1500)
    }

    fun launch(ctx: Context, auto: Boolean = false) {
        try { ctx.startActivity(Intent(ctx, AodActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("auto", auto)) } catch (e: Exception) { }
    }
}
