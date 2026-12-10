package com.pebble.battery

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// =========================================================================================== Widgets
@Composable
fun WidgetsPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = Hub.cur; val st = Hub.settings
    var sizeSel by remember { mutableStateOf(0) }
    val size = WidgetSize.entries[sizeSel.coerceIn(0, WidgetSize.entries.size - 1)]
    fun add(k: WidgetKind) { if (!Widgets.pin(ctx, k, size)) toast(ctx, "Press and hold the home screen, then pick Widgets and Pebble Battery.") }
    @Composable
    fun card(k: WidgetKind, modifier: Modifier) {
        val z = k.resolve(size); val (dw, dh) = k.dims(size)
        val bmp = remember(k, z, c?.t, st.theme, st.accent, st.customAccent, Hub.settings.tempF) { WidgetRender.bitmap(ctx, k, dw, dh, z).asImageBitmap() }
        SoftCard(modifier, radius = 24.dp) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(PB.Chip).padding(8.dp), contentAlignment = Alignment.Center) {
                    if (z == WidgetSize.Tiny) Image(bmp, k.label, Modifier.size(dw.dp, dh.dp), contentScale = ContentScale.Fit)
                    else Image(bmp, k.label, Modifier.fillMaxWidth().aspectRatio(dw.toFloat() / dh), contentScale = ContentScale.Fit)
                }
                Text(k.label, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PB.Ink)
                Text(if (z == WidgetSize.Default) k.size else z.label, fontSize = 12.sp, color = PB.Muted)
                SmallButton("Add", Modifier.fillMaxWidth()) { add(k) }
            }
        }
    }
    PageScaffold("Widgets", onBack) {
        Text("${WidgetKind.entries.size} layouts for your home screen, each in 3 sizes", fontSize = 13.sp, color = PB.Muted)
        Segmented(listOf("Default", "2 × 1", "1 × 1"), sizeSel) { sizeSel = it }
        if (size == WidgetSize.Default) {
            val narrow = WidgetKind.entries.filter { it.wDp < 200 }; val wide = WidgetKind.entries.filter { it.wDp >= 200 }
            narrow.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { k -> card(k, Modifier.weight(1f)) }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            wide.forEach { k -> card(k, Modifier.fillMaxWidth()) }
        } else {
            WidgetKind.entries.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { k -> card(k, Modifier.weight(1f)) }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            PanelHint(if (size == WidgetSize.Wide) "Temperature and Time left were already 2 × 1, so they are the same widgets as in the Default list. A 2 × 1 widget can also be stretched wider on the home screen." else "A 1 × 1 widget shows one figure and cannot be resized.")
        }
        PanelHint("Widgets follow your theme and accent. They refresh every few minutes and whenever the level changes, not every second.")
    }
}

// =========================================================================================== Bluetooth
@Composable
fun DevicesPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(BtBattery.hasPermission(ctx)) }
    val tick = rememberResumeTick()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> granted = ok; if (ok) { BtBattery.start(ctx); BtBattery.refresh(ctx) } }
    LaunchedEffect(tick, granted) { granted = BtBattery.hasPermission(ctx); if (granted) { BtBattery.start(ctx); BtBattery.refresh(ctx) } }
    PageScaffold("Bluetooth", onBack, actions = { IconPill(PmIcons.Refresh, "Refresh") { BtBattery.refresh(ctx) } }) {
        if (!granted) NoticeCard("Allow nearby devices", "Android needs your OK before an app can see paired Bluetooth devices. Only their names and battery levels are read, and nothing leaves the phone.", "Allow") { if (Build.VERSION.SDK_INT >= 31) launcher.launch(Manifest.permission.BLUETOOTH_CONNECT) else granted = true }
        else {
            val list = BtBattery.list
            if (list.isEmpty()) SoftCard(Modifier.fillMaxWidth()) { EmptyNote("No paired devices found. Pair earbuds, a watch or a speaker in Android's Bluetooth settings and they show up here.") }
            else PanelGroup {
                list.forEach { d ->
                    PanelRow(d.name, BIcons.Bluetooth, (if (d.connected) "Connected" else "Not connected") + (if (d.type.isNotBlank()) " · " + d.type else "") + if (d.level < 0) " · battery not reported" else "", subLines = 2,
                        trailing = { if (d.level >= 0) Tag("${d.level}%", if (d.level <= 20) 3 else 0) else Tag("–", 1) })
                }
            }
            PanelHint("Levels come from the phone's Bluetooth stack. Many earbuds, watches and headsets report one; some devices never do, and a level can lag by a few minutes. The Bluetooth widget shows the same list.")
        }
    }
}

// =========================================================================================== Wakelocks
@Composable
fun WakelocksPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    val tick = rememberResumeTick()
    var res by remember { mutableStateOf<WakeResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    val has = remember(tick, res) { Wakelocks.hasDump(ctx) }
    fun read() { if (busy) return; busy = true; scope.launch { res = withContext(Dispatchers.IO) { Wakelocks.read(ctx) }; busy = false } }
    LaunchedEffect(has) { if (has && res == null) read() }
    PageScaffold("Wakelocks", onBack, actions = { if (has) IconPill(PmIcons.Refresh, "Read again", enabled = !busy) { read() } }) {
        if (!has) {
            NoticeCard("One-time setup", "Android keeps a list of what stopped the phone from sleeping, but only lets apps read it once you grant a permission over ADB. You do this once, from a computer.")
            Section("How") {
                Fine("1. Turn on Developer options, then USB debugging, and connect the phone to a computer.")
                Fine("2. Run this command on the computer:")
                DetailBox("Command") { Text(Wakelocks.GRANT_CMD, fontSize = 12.sp, color = PB.Ink, lineHeight = 17.sp) }
                SmallButton("Copy command", Modifier.fillMaxWidth()) { clip.setText(AnnotatedString(Wakelocks.GRANT_CMD)); toast(ctx, "Copied") }
                Fine("If Android later says it refused the request, run this second one too:")
                DetailBox("Second command, only if needed") { Text(Wakelocks.GRANT_CMD_EXTRA, fontSize = 12.sp, color = PB.Ink, lineHeight = 17.sp) }
                Fine("3. Come back here. This page checks again when you return.")
                Fine("Pebble Battery never needs a computer for anything else. If the command is refused on your phone, your maker has locked this permission and the monitor cannot work there.")
            }
        } else {
            val r = res
            when {
                busy && r == null -> SoftCard(Modifier.fillMaxWidth()) { EmptyNote("Reading…") }
                r == null -> {}
                !r.ok -> NoticeCard("Could not read the list", r.message, "Try again") { read() }
                r.list.isEmpty() -> SoftCard(Modifier.fillMaxWidth()) { EmptyNote(r.message.ifBlank { "No app is holding the phone awake for long. That is good." }) }
                else -> {
                    PanelGroup {
                        r.list.forEach { w ->
                            PanelRow(w.owner, BIcons.LockOpen, w.tag + if (w.count > 0) " · ${w.count} times" else "", subLines = 2, trailing = { Text(fmtDur(w.ms), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PB.Ink, style = Pnum) })
                        }
                    }
                    PanelHint("Time each app kept the CPU awake, from Android's own battery statistics, since the last full charge. A long time with the screen off is what drains the battery overnight.")
                }
            }
        }
    }
}

// =========================================================================================== Always-on
@Composable
fun AodPage(onBack: () -> Unit) {
    val ctx = LocalContext.current; val st = Hub.settings; val c = Hub.cur
    val tick = rememberResumeTick()
    val canDraw = remember(tick) { Overlay.canDraw(ctx) }
    val listener = remember(tick) { NotifBridge.listenerEnabled(ctx) }
    PageScaffold("Always-on screen", onBack) {
        Box(Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(28.dp)).background(Color.Black), contentAlignment = Alignment.Center) {
            AodFace(st.aodStyle, c?.level ?: 47, c?.let { it.status == STATUS_CHARGING } ?: true, c?.watts ?: 7.6, c?.let { fmtTemp(it.tenthC, st.tempF) } ?: "33.4°C", 0.5f)
        }
        Section("Style") { WideSegmented(listOf("Clock", "Ring", "Number"), st.aodStyle) { i -> Hub.update { it.copy(aodStyle = i) } } }
        if (!canDraw) NoticeCard("Allow display over other apps", "Android only lets an app open a screen from the background if you allow this once. Without it you can still start the screen by hand.", "Open settings") { Overlay.openSettings(ctx) }
        PanelGroup {
            PanelToggle("Open while charging", "Shows the screen by itself when the phone is charging and the screen turns off.", st.aodOn, BIcons.Moon) { v -> Hub.update { it.copy(aodOn = v) } }
            PanelToggle("Dim after a while", "Goes very dark after 10 seconds, to save battery and your eyes.", st.aodDim, BIcons.Sun) { v -> Hub.update { it.copy(aodDim = v) } }
            PanelToggle("Move a little", "Shifts everything by a few pixels now and then, so an OLED screen does not burn in.", st.aodShift, BIcons.Gauge) { v -> Hub.update { it.copy(aodShift = v) } }
        }
        PanelGroup {
            PanelToggle("Notification icons", "Small icons of what is waiting. Needs notification access.", st.aodNotifs, BIcons.Message) { v -> Hub.update { it.copy(aodNotifs = v) } }
            PanelToggle("Media controls", "Title, play and pause, next and previous. Needs notification access.", st.aodMedia, BIcons.Play) { v -> Hub.update { it.copy(aodMedia = v) } }
        }
        if ((st.aodNotifs || st.aodMedia) && !listener) NoticeCard("Allow notification access", "Android shows this only in its own settings. Pebble Battery reads which apps have a notification and what is playing, and sends nothing anywhere.", "Open settings") { NotifBridge.openSettings(ctx) }
        BigButton("Start now", Modifier.fillMaxWidth()) { Aod.launch(ctx) }
        PanelHint("Touch the screen to close it. This is a screen the app opens: it keeps the display on and dims it, like a bedside clock. It is not Android\u2019s own always-on display, which apps cannot use. Black with light text suits OLED phones best.")
    }
}

// =========================================================================================== Overlay
@Composable
fun OverlayPage(onBack: () -> Unit) {
    val ctx = LocalContext.current; val st = Hub.settings; val c = Hub.cur
    val tick = rememberResumeTick()
    val canDraw = remember(tick) { Overlay.canDraw(ctx) }
    var y by remember { mutableFloatStateOf(st.overlayY.toFloat()) }
    PageScaffold("Overlay", onBack) {
        Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(28.dp)).background(PB.Seg), contentAlignment = Alignment.TopStart) {
            Column(Modifier.padding(18.dp).clip(RoundedCornerShape(18.dp)).background(Color(0xCC000000)).padding(horizontal = 14.dp, vertical = 10.dp)) {
                Overlay.lines(c, st.overlayWhat, st.tempF, Hub.ttf).forEachIndexed { i, t -> Text(t, fontSize = if (i == 1) 20.sp else 12.sp, fontWeight = if (i == 1) FontWeight.ExtraBold else FontWeight.Bold, color = Color.White, style = Pnum) }
            }
        }
        if (!canDraw) NoticeCard("Allow display over other apps", "The overlay is a small label that floats above other apps. Android needs your OK once.", "Open settings") { Overlay.openSettings(ctx) }
        PanelGroup { PanelToggle("Show the overlay", "A small label with the battery, over every app.", st.overlayOn && canDraw, BIcons.Eye) { v -> if (!canDraw) Overlay.openSettings(ctx) else Hub.update { it.copy(overlayOn = v) } } }
        Section("What it shows") { WideSegmented(listOf("Level + temp", "Level", "Power"), st.overlayWhat) { i -> Hub.update { it.copy(overlayWhat = i) } } }
        Section("Height") {
            Slider(y, { y = it }, valueRange = 0f..600f, onValueChangeFinished = { Hub.update { it.copy(overlayY = y.toInt()) } }, colors = SliderDefaults.colors(thumbColor = PB.Blue, activeTrackColor = PB.Blue, inactiveTrackColor = PB.Seg))
            Fine("Distance from the top of the screen. It does not take touches, so apps under it work as usual.")
        }
    }
}

// =========================================================================================== Backup
@Composable
private fun PassField(value: String, onValue: (String) -> Unit, hint: String) {
    Box(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(20.dp)).background(PB.Chip).padding(horizontal = 18.dp), contentAlignment = Alignment.CenterStart) {
        if (value.isEmpty()) Text(hint, color = PB.Muted, fontSize = 15.sp)
        BasicTextField(value, onValue, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            textStyle = TextStyle(fontSize = 16.sp, color = PB.Ink), cursorBrush = SolidColor(PB.Blue), modifier = Modifier.fillMaxWidth())
    }
}

@Composable
fun BackupPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pass by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var rpass by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<android.net.Uri?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val save = rememberSaveFile("application/octet-stream") { uri -> saveAsync(scope, ctx, uri) { BackupCrypto.seal(Hub.bundle(), pass.toCharArray()) } }
    val pick = rememberPickFile { picked = it }
    PageScaffold("Backup", onBack) {
        Section("Save a backup") {
            Fine("Everything on this phone: every reading, every session and every setting, in one file. It is locked with your passphrase (AES-256) and cannot be opened without it. If you forget the passphrase, nobody can recover the file.")
            PassField(pass, { pass = it }, "Passphrase (8 or more characters)")
            PassField(again, { again = it }, "Type it again")
            BigButton("Save backup", Modifier.fillMaxWidth(), enabled = pass.length >= 8 && pass == again) { save("pebble-backup.pbk") }
            if (pass.isNotEmpty() && again.isNotEmpty() && pass != again) Fine("The two passphrases are different.")
        }
        Section("Restore a backup") {
            Fine("Restoring replaces the history and settings on this phone with what is in the file.")
            PanelGroup { PanelRow(if (picked == null) "Choose a backup file" else "File chosen", BIcons.Upload, if (picked == null) "Opens Android's file picker" else picked.toString().substringAfterLast('/').take(60), subLines = 1, trailing = { Chev() }, onClick = { pick() }) }
            PassField(rpass, { rpass = it }, "Passphrase")
            BigButton(if (busy) "Restoring…" else "Restore", Modifier.fillMaxWidth(), danger = true, enabled = picked != null && rpass.isNotEmpty() && !busy) {
                val uri = picked ?: return@BigButton
                busy = true
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        val raw = Files.read(ctx, uri) ?: return@withContext 0
                        val plain = BackupCrypto.open(raw, rpass.toCharArray()) ?: return@withContext 1
                        if (Hub.restore(plain)) 2 else 3
                    }
                    busy = false
                    toast(ctx, when (ok) { 0 -> "Could not read that file"; 1 -> "Wrong passphrase, or not a Pebble Battery backup"; 2 -> "Backup restored"; else -> "That backup is empty" })
                    if (ok == 2) { rpass = ""; picked = null }
                }
            }
        }
        Section("Delete history") {
            Fine("Removes every stored reading, session and alert from this phone. Settings stay. This cannot be undone, so save a backup first if you may want it.")
            if (!confirmClear) BigButton("Delete all history", Modifier.fillMaxWidth(), primary = false, danger = true) { confirmClear = true }
            else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BigButton("Keep it", Modifier.weight(1f), primary = false) { confirmClear = false }
                BigButton("Yes, delete", Modifier.weight(1f), danger = true) { Hub.clearHistory(); confirmClear = false; toast(ctx, "History deleted") }
            }
        }
    }
}

// =========================================================================================== Settings
@Composable
fun SettingsPage(onBack: () -> Unit) {
    val ctx = LocalContext.current; val st = Hub.settings
    val tick = rememberResumeTick()
    val exempt = remember(tick) { Perms.batteryExempt(ctx) }
    val notif = remember(tick) { Perms.notifications(ctx) }
    val usage = remember(tick) { UsageReader.hasAccess(ctx) }
    val intervals = listOf(15, 30, 60, 120, 300)
    PageScaffold("Settings", onBack) {
        Section("Look") {
            AppTheme.entries.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { th -> ThemeTile(th, st, Modifier.weight(1f)) { Hub.update { it.copy(theme = th) } } }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (st.theme != AppTheme.DynamicYou) { SectionLabel("Accent colour"); AccentRow(st, onCustom = { Ui.sheet = Sheet.CustomColor }) { a -> Hub.update { it.copy(accent = a) } } }
            PanelGroup {
                PanelToggle("Soft glow", "A gentle accent glow behind raised buttons.", st.glow, BIcons.Sun) { v -> Hub.update { it.copy(glow = v) } }
                PanelToggle("Smooth motion", "Springy taps and slides. Turn off for plain, quick changes.", st.smooth, BIcons.Gauge) { v -> Hub.update { it.copy(smooth = v) } }
                PanelToggle("Use the system font", "Instead of the Pebble typeface.", st.sysFont, BIcons.File) { v -> Hub.update { it.copy(sysFont = v) } }
            }
        }
        Section("Battery") {
            PanelGroup {
                PanelRow("Design capacity", BIcons.Battery, if (st.designMah > 0) thousands(st.designMah) + " mAh" else "Not set", subLines = 1, trailing = { Chev() }, onClick = { Ui.sheet = Sheet.Design })
                PanelToggle("Two-cell battery", "For phones with two cells in series. Doubles the capacity readings.", st.calib.twoCell, BIcons.Battery) { v -> Hub.update { it.copy(calib = it.calib.copy(twoCell = v)) } }
                PanelToggle("Show Fahrenheit", null, st.tempF, BIcons.Thermo) { v -> Hub.update { it.copy(tempF = v) } }
                PanelControl("Current unit", BIcons.Gauge, "If the current looks 1 000 times too big or too small") { WideSegmented(listOf("Automatic", "mA", "µA"), st.calib.unitMode) { i -> Hub.update { it.copy(calib = it.calib.copy(unitMode = i)) } } }
                PanelControl("Charging shows as", BIcons.Plug, "What your phone reports while charging") { WideSegmented(listOf("Automatic", "Positive", "Negative"), st.calib.signMode) { i -> Hub.update { it.copy(calib = it.calib.copy(signMode = i)) } } }
            }
        }
        Section("Recording") {
            PanelGroup {
                PanelControl("How often", BIcons.Clock, "More often is smoother and uses a little more battery") {
                    WideSegmented(listOf("15 s", "30 s", "1 min", "2 min", "5 min"), intervals.indexOf(st.intervalSec).coerceAtLeast(2)) { i -> Hub.update { it.copy(intervalSec = intervals[i]) } }
                }
                PanelToggle("Keep recording", "A small notification shows while it runs, so Android does not stop it.", Hub.running, BIcons.Play) { v -> if (v) Hub.startMonitor() else Hub.stopMonitor() }
                PanelRow("Battery optimisation", BIcons.Battery, if (exempt) "Unrestricted" else "Restricted: Android may pause recording", subLines = 2, trailing = { Chev() }, onClick = { Perms.requestBatteryExempt(ctx) })
                PanelRow("Keep the monitor running", BIcons.Bolt, "Holes in the history, and the phone settings that cause them", subLines = 2, trailing = { Chev() }, onClick = { Ui.sheet = Sheet.Background })
                PanelRow("Notifications", BIcons.Bell, if (notif) "Allowed" else "Off: alarms cannot show", subLines = 1, trailing = { Chev() }, onClick = { Perms.openNotificationSettings(ctx) })
                PanelRow("Usage access", BIcons.Bars, if (usage) "Allowed" else "Off: no per-app estimate", subLines = 1, trailing = { Chev() }, onClick = { UsageReader.openSettings(ctx) })
            }
        }
        Section("Your data") {
            PanelGroup {
                PanelRow("History", BIcons.History, "Every charge and discharge", subLines = 1, trailing = { Chev() }, onClick = { Ui.open(Page.History) })
                PanelRow("Reports and exports", BIcons.File, "PDF, CSV", subLines = 1, trailing = { Chev() }, onClick = { Ui.open(Page.Reports) })
                PanelRow("Backup and restore", BIcons.Lock, "Passphrase protected", subLines = 1, trailing = { Chev() }, onClick = { Ui.open(Page.Backup) })
            }
        }
        Section("Everything is included") {
            Fine("No ads, no locked features, no account. Overlay, the always-on screen, long history, per-app estimates and every widget are all on.")
            PanelGroup { PanelRow("Updates and about", PmIcons.Info, if (Updater.hasUpdate) "A new version is waiting" else "Version, check for updates", subLines = 1, trailing = { Chev() }, onClick = { Ui.open(Page.Updates) }) }
        }
    }
}
