package com.pebble.battery

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DateFormat
import java.util.Date

private fun openUrl(ctx: Context, url: String) {
    try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
}

private fun buildCode(ctx: Context): Long = try {
    @Suppress("DEPRECATION") val p = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
    if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else @Suppress("DEPRECATION") p.versionCode.toLong()
} catch (e: Exception) { 0L }

/** A card at the top of Home while a newer release is waiting. Shows nothing otherwise. Also starts the automatic check when the app opens. */
@Composable
fun UpdateBanner(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Updater.ensureLoaded(ctx); Updater.autoCheckOnOpen(ctx) }
    val info = Updater.pendingInfo
    if (!Updater.hasUpdate || info == null) return
    val line = when (Updater.state) {
        is UpdateState.Downloading -> "Downloading…"
        is UpdateState.Ready -> "Ready to install"
        is UpdateState.Installing -> "Installing…"
        else -> "Tap to see what's new"
    }
    SoftCard(modifier.fillMaxWidth().bouncy(onClick = onOpen)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(PB.Brand), contentAlignment = Alignment.Center) { Icon(BIcons.Download, null, Modifier.size(22.dp), PB.OnAccent) }
            Column(Modifier.weight(1f)) {
                Text("Update available", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = PB.Ink)
                Text("${info.tag} · $line", fontSize = 12.sp, color = PB.Muted)
            }
            Icon(PmIcons.Chevron, null, Modifier.size(18.dp), PB.Muted)
        }
    }
}

@Composable
private fun Bar(fraction: Float) = Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(8.dp)).background(PB.Seg)) {
    Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(8.dp).clip(RoundedCornerShape(8.dp)).background(PB.Blue))
}

/** "Updates & about": version, check, download, install, and the update settings. */
@Composable
fun UpdatesPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val tick = rememberResumeTick()
    LaunchedEffect(Unit) { Updater.ensureLoaded(ctx) }
    val installed = remember(ctx) { Updater.installedVersion(ctx) }
    val s = Updater.state
    val st = Hub.settings
    val canInstall = remember(tick, s) { Updater.canInstall(ctx) }

    PageScaffold("Updates & about", onBack) {
        SoftCard(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                PebbleMark(64.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Pebble Battery", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink)
                    Text("Version $installed", fontSize = 13.sp, color = PB.Muted)
                    when (s) {
                        is UpdateState.UpToDate -> Tag("Up to date")
                        is UpdateState.Available -> Tag(if (s.info.tag == Updater.skipped) "${s.info.tag} skipped" else "${s.info.tag} available", if (s.info.tag == Updater.skipped) 1 else 0)
                        is UpdateState.Downloading -> Tag("Downloading ${s.info.tag}")
                        is UpdateState.Ready -> Tag("${s.info.tag} ready")
                        is UpdateState.Installing -> Tag("Installing ${s.info.tag}")
                        is UpdateState.Failed -> Tag("Update problem", 3)
                        is UpdateState.NoReleases -> Tag("No releases yet", 1)
                        else -> {}
                    }
                }
            }
        }

        when (s) {
            is UpdateState.Idle, is UpdateState.UpToDate, is UpdateState.NoReleases -> SoftCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (s) {
                        is UpdateState.UpToDate -> { Text("You're on the latest version.", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = PB.Ink); Text("Last checked ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(s.checkedAt))}.", fontSize = 13.sp, color = PB.Muted) }
                        is UpdateState.NoReleases -> { Text("Nothing to download yet.", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = PB.Ink); Text("No release with a version number is published on ${st.updRepo} yet. When one is, it shows up here.", fontSize = 13.sp, color = PB.Muted, lineHeight = 18.sp) }
                        else -> { Text("Check whether a newer version is out.", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = PB.Ink); Text("This asks GitHub for the list of releases of ${st.updRepo}. Nothing else is sent.", fontSize = 13.sp, color = PB.Muted, lineHeight = 18.sp) }
                    }
                    BigButton("Check for updates", Modifier.fillMaxWidth()) { Updater.check(ctx, true) }
                }
            }

            is UpdateState.Checking -> SoftCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Checking GitHub…", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = PB.Ink)
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = PB.Blue, trackColor = PB.Seg)
                }
            }

            is UpdateState.Available -> {
                val info = s.info
                SoftCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(info.title, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink)
                        Text(listOf(info.tag, UpdateMath.niceDate(info.published), info.asset?.let { if (it.size > 0) fmtBytes(it.size) else "" } ?: "").filter { it.isNotEmpty() }.joinToString(" · "), fontSize = 13.sp, color = PB.Muted)
                        val notes = UpdateMath.plainNotes(info.notes)
                        if (notes.isNotEmpty()) DetailBox("What's new") { Text(notes, fontSize = 13.sp, color = PB.Ink, lineHeight = 19.sp) }
                        if (info.asset != null) BigButton("Download" + (if (info.asset.size > 0) " · ${fmtBytes(info.asset.size)}" else ""), Modifier.fillMaxWidth()) { Updater.download(ctx) }
                        else NoticeCard("No APK attached", "This release has no .apk file yet, so there is nothing to download. Open it on GitHub to see why.", "Open on GitHub") { openUrl(ctx, info.page.ifBlank { "https://github.com/${st.updRepo}/releases" }) }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (info.tag == Updater.skipped) SmallButton("Stop skipping", Modifier.weight(1f), primary = false) { Updater.unskip(ctx) }
                            else SmallButton("Skip this version", Modifier.weight(1f), primary = false) { Updater.skip(ctx, info.tag) }
                            SmallButton("View on GitHub", Modifier.weight(1f), primary = false) { openUrl(ctx, info.page.ifBlank { "https://github.com/${st.updRepo}/releases" }) }
                        }
                    }
                }
            }

            is UpdateState.Downloading -> SoftCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Downloading ${s.info.tag}", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = PB.Ink)
                    if (s.total > 0) Bar(s.done.toFloat() / s.total) else LinearProgressIndicator(Modifier.fillMaxWidth(), color = PB.Blue, trackColor = PB.Seg)
                    Text(if (s.total > 0) "${fmtBytes(s.done)} of ${fmtBytes(s.total)}" else fmtBytes(s.done), fontSize = 13.sp, color = PB.Muted)
                    BigButton("Cancel", Modifier.fillMaxWidth(), primary = false) { Updater.cancel() }
                }
            }

            is UpdateState.Ready -> SoftCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("${s.info.tag} is ready to install", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = PB.Ink)
                    if (s.verified) Tag("Checksum matches the release") else Tag("No checksum published, so the file could not be verified", 2)
                    Text("Android will ask you to confirm, then restart the app.", fontSize = 13.sp, color = PB.Muted)
                    if (!canInstall) NoticeCard("Allow installs once", "Android needs your OK before an app can install updates. Open the settings page, switch on \"Allow from this source\" for Pebble Battery, then come back.", "Open settings") { Updater.openInstallPermission(ctx) }
                    BigButton("Install update", Modifier.fillMaxWidth(), enabled = canInstall) { Updater.install(ctx) }
                }
            }

            is UpdateState.Installing -> SoftCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Waiting for Android…", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = PB.Ink)
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = PB.Blue, trackColor = PB.Seg)
                    Text("Confirm the install if Android asks. The app restarts when it is done.", fontSize = 13.sp, color = PB.Muted)
                }
            }

            is UpdateState.Failed -> SoftCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("That did not work", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = PB.Ink)
                    Text(s.message, fontSize = 13.sp, color = PB.Muted, lineHeight = 18.sp)
                    BigButton("Try again", Modifier.fillMaxWidth()) { if (s.info?.asset != null) Updater.download(ctx) else Updater.check(ctx, true) }
                }
            }
        }

        SectionLabel("Updates")
        PanelGroup {
            PanelToggle("Check automatically", "About once a day while you have a network. You get a notification when a new version is out.", st.updAuto, BIcons.Download) { v -> Hub.update { it.copy(updAuto = v) } }
            PanelToggle("Include pre-releases", "Betas and release candidates. Leave off for tested releases only.", st.updPre, BIcons.Eye) { v -> Hub.update { it.copy(updPre = v) } }
        }
        PanelHint("Updates are installed by Android's own installer, which asks you first. An update only installs if it is signed with the same key as the app on this phone.")

        SectionLabel("About")
        PanelGroup {
            PanelRow("Version", PmIcons.Info, "$installed (build ${buildCode(ctx)})", subLines = 1)
            PanelRow("Releases and source", PmIcons.Link, "github.com/${st.updRepo}/releases", subLines = 1, onClick = { openUrl(ctx, "https://github.com/${st.updRepo}/releases") })
        }
        PanelHint("Pebble Battery reads your battery's own sensors on this phone. Per-app battery use is an estimate, and health is estimated from your charge history. Nothing leaves the phone except the update check above.")
    }
}
