package com.pebble.battery

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** First run: welcome, permissions, battery size and look, done. Every choice applies at once and can be changed later in Settings. */
@Composable
fun SetupScreen() {
    val steps = 4
    var step by remember { mutableIntStateOf(0) }
    val ctx = LocalContext.current
    val s = Hub.settings
    val tick = rememberResumeTick()
    var design by remember { mutableStateOf(s.designMah.takeIf { it > 0 }?.toString() ?: "") }
    var askedNotif by remember { mutableStateOf(false) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { askedNotif = true }
    val notifOk = remember(tick, askedNotif) { Perms.notifications(ctx) }
    val usageOk = remember(tick) { UsageReader.hasAccess(ctx) }
    val batteryOk = remember(tick) { Perms.batteryExempt(ctx) }

    fun finish() {
        design.toIntOrNull()?.takeIf { it in 1000..30_000 }?.let { Hub.setDesign(it) }
        Hub.update { it.copy(setupDone = true) }
        Hub.startMonitor()
    }

    Column(Modifier.fillMaxSize().background(PB.Backdrop).systemBarsPadding().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(steps) { i ->
                    val w by animateDpAsState(if (i == step) 28.dp else 8.dp, spring(dampingRatio = 0.7f, stiffness = 400f), label = "dot")
                    val c by animateColorAsState(if (i <= step) PB.Blue else PB.Seg, tween(250), label = "dotc")
                    Box(Modifier.height(8.dp).width(w).clip(CircleShape).background(c))
                }
            }
            if (step < steps - 1) Text("Skip", color = PB.Muted, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(50)).bouncy { finish() }.padding(horizontal = 14.dp, vertical = 10.dp))
        }
        Box(Modifier.weight(1f)) {
            AnimatedContent(step, label = "setup", transitionSpec = {
                val fwd = targetState > initialState
                (slideInHorizontally(tween(340)) { if (fwd) it / 3 else -it / 3 } + fadeIn(tween(300))) togetherWith (slideOutHorizontally(tween(260)) { if (fwd) -it / 3 else it / 3 } + fadeOut(tween(160)))
            }) { i ->
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 10.dp)) {
                    when (i) {
                        0 -> {
                            Box(Modifier.fillMaxWidth().padding(top = 18.dp), contentAlignment = Alignment.Center) { PebbleMark(112.dp, Modifier.staggerIn(0)) }
                            Text("Pebble Battery", Modifier.fillMaxWidth().padding(top = 22.dp).staggerIn(1), fontSize = 28.sp, fontWeight = FontWeight.Black, color = PB.Ink, textAlign = TextAlign.Center, letterSpacing = (-1).sp)
                            Text("See what your battery is really doing.", Modifier.fillMaxWidth().padding(top = 6.dp).staggerIn(2), fontSize = 15.sp, color = PB.Muted, textAlign = TextAlign.Center)
                            Box(Modifier.staggerIn(3)) {
                                PanelGroup {
                                    PanelRow("Live charging speed", BIcons.Bolt, "Current, power and a time to full learned from your own charges.")
                                    PanelRow("Health estimate", BIcons.Heart, "Capacity worked out from your charging, month by month.")
                                    PanelRow("Alarms that make sense", BIcons.Bell, "Full, low, hot and fast drain, with quiet hours.")
                                    PanelRow("Private", PmIcons.Shield, "Everything stays on this phone.")
                                }
                            }
                        }
                        1 -> {
                            PanelTitle("A few permissions", "All optional. The app works without them, with less to show.")
                            PanelGroup {
                                PanelRow("Notifications", BIcons.Bell, if (notifOk) "Allowed" else "For alarms, the charge summary and the status bar number.", trailing = { if (!notifOk) SmallButton("Allow", primary = true) { if (Build.VERSION.SDK_INT >= 33 && !askedNotif) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) else Perms.openNotificationSettings(ctx) } else Tag("On", 0) })
                                PanelRow("Usage access", BIcons.Bars, if (usageOk) "Allowed" else "Lets it list which apps were on screen, to estimate what each one used.", trailing = { if (!usageOk) SmallButton("Allow", primary = true) { UsageReader.openSettings(ctx) } else Tag("On", 0) })
                                PanelRow("Keep recording", BIcons.Battery, if (batteryOk) "Allowed" else "Stops Android from pausing the recorder when the phone is idle.", trailing = { if (!batteryOk) SmallButton("Allow", primary = true) { Perms.requestBatteryExempt(ctx) } else Tag("On", 0) })
                            }
                            PanelHint("Usage access opens Android's settings. Switch on Pebble Battery there, then come back.")
                        }
                        2 -> {
                            PanelTitle("Your battery and your look", "The size lets health and times use real numbers.")
                            NumberField(design, { design = it }, "mAh")
                            PanelHint("Your phone's battery size, for example 5 000. Find it in the specs, or skip it and add it later on the Health tab.")
                            Spacer(Modifier.height(14.dp))
                            SectionLabel("Theme")
                            Spacer(Modifier.height(8.dp))
                            AppTheme.entries.chunked(2).forEach { row ->
                                Row(Modifier.padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    row.forEach { th -> ThemeTile(th, s, Modifier.weight(1f)) { Hub.update { it.copy(theme = th) } } }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                            if (s.theme != AppTheme.DynamicYou) { SectionLabel("Accent colour"); Spacer(Modifier.height(8.dp)); AccentRow(s) { a -> Hub.update { it.copy(accent = a) } } }
                        }
                        else -> {
                            Box(Modifier.fillMaxWidth().padding(top = 18.dp), contentAlignment = Alignment.Center) { PebbleMark(88.dp, Modifier.staggerIn(0)) }
                            Text("You're set", Modifier.fillMaxWidth().padding(top = 18.dp).staggerIn(1), fontSize = 28.sp, fontWeight = FontWeight.Black, color = PB.Ink, textAlign = TextAlign.Center, letterSpacing = (-0.8).sp)
                            Text("Recording starts now. Health and time estimates sharpen after a few charges.", Modifier.fillMaxWidth().padding(top = 6.dp, start = 12.dp, end = 12.dp).staggerIn(2), fontSize = 15.sp, color = PB.Muted, textAlign = TextAlign.Center, lineHeight = 21.sp)
                            Box(Modifier.staggerIn(3)) {
                                PanelGroup {
                                    PanelRow("Everything is unlocked", PmIcons.Check, "No ads, no purchases, no account.")
                                    PanelRow("Menu", PmIcons.Gear, "Temperature, alarms, history, widgets, always-on screen, backup and updates are behind the gear on Home.")
                                }
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (step > 0) BigButton("Back", Modifier.weight(1f), primary = false) { step-- }
            BigButton(when (step) { 0 -> "Get started"; steps - 1 -> "Start recording"; else -> "Next" }, Modifier.weight(if (step > 0) 2f else 1f)) { if (step == steps - 1) finish() else step++ }
        }
    }
}
