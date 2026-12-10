package com.pebble.battery

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/** Pages that open full screen from the Menu (and from notifications). */
sealed interface Page {
    data object Temp : Page
    data object Alarms : Page
    data object History : Page
    data object Reports : Page
    data object Widgets : Page
    data object Devices : Page
    data object Wakelocks : Page
    data object Aod : Page
    data object Overlay : Page
    data object Backup : Page
    data object Settings : Page
    data object Updates : Page
    data object Diagnostics : Page
    data object BatteryInfo : Page
    data object Level : Page
    data object Session : Page
    data object Current : Page
}

/** Bottom sheets. */
sealed interface Sheet {
    data object Menu : Sheet
    data object NewAlarm : Sheet
    data object Design : Sheet
    data object CustomColor : Sheet           // the custom accent colour picker
    data object Background : Sheet            // keep the monitor running (silences found, phone settings to change)
    data class Detail(val s: Session) : Sheet
}

/** Where the person is. One activity, so one holder is enough; the activity reads it for Back and for notification links. */
object Ui {
    var tab by mutableIntStateOf(0)            // 0 Home, 1 Charging, 2 Health, 3 Usage, 4 History
    var page: Page? by mutableStateOf(null)
    var sheet: Sheet? by mutableStateOf(null)
    var historyTab by mutableIntStateOf(0)     // 0 charges, 1 discharges (the History page starts here)
    var historyFilter by mutableIntStateOf(History.ALL)          // the History tab: all, charging, discharging
    var historyRange by mutableIntStateOf(History.EVERYTHING)    // the History tab: 7 days, 30 days, all time

    fun open(p: Page) { sheet = null; page = p }

    /** Opens what a notification asked for: the extra "page" is a Page name. */
    fun openByName(name: String?) {
        when (name) {
            "Updates" -> open(Page.Updates)
            "Diagnostics" -> open(Page.Diagnostics)
            "BatteryInfo" -> open(Page.BatteryInfo)
            "Level" -> open(Page.Level)
            "Session" -> open(Page.Session)
            "Current" -> open(Page.Current)
            "History" -> open(Page.History)
            "Reports" -> open(Page.Reports)
            "Alarms" -> open(Page.Alarms)
            "Temp" -> open(Page.Temp)
            "Health" -> { page = null; sheet = null; tab = 2 }
            "Charging" -> { page = null; sheet = null; tab = 1 }
        }
    }
}

@Composable
private fun PageHost(p: Page, back: () -> Unit) {
    when (p) {
        Page.Temp -> TempPage(back)
        Page.Alarms -> AlarmsPage(back)
        Page.History -> HistoryPage(back)
        Page.Reports -> ReportsPage(back)
        Page.Widgets -> WidgetsPage(back)
        Page.Devices -> DevicesPage(back)
        Page.Wakelocks -> WakelocksPage(back)
        Page.Aod -> AodPage(back)
        Page.Overlay -> OverlayPage(back)
        Page.Backup -> BackupPage(back)
        Page.Settings -> SettingsPage(back)
        Page.Updates -> UpdatesPage(back)
        Page.Diagnostics -> DiagnosticsPage(back)
        Page.BatteryInfo -> BatteryInfoPage(back)
        Page.Level -> LevelPage(back)
        Page.Session -> SessionPage(back)
        Page.Current -> CurrentPage(back)
    }
}

/** The app after setup: four tabs with a bottom bar, pages over the top, sheets over that. */
@Composable
fun Shell() {
    val page = Ui.page
    var last by remember { mutableStateOf<Page?>(null) }
    SideEffect { if (page != null) last = page }
    val shown = page ?: last

    BackHandler(enabled = Ui.sheet == null && Ui.page != null) { Ui.page = null }
    BackHandler(enabled = Ui.sheet == null && Ui.page == null && Ui.tab != 0) { Ui.tab = 0 }

    // a charge just ended while the app was closed: show its summary once
    val summary = Hub.summary
    LaunchedEffect(summary) { if (summary != null && Ui.sheet == null && Ui.page == null) Ui.sheet = Sheet.Detail(summary) }

    Box(Modifier.fillMaxSize()) {
        Tabs()
        AnimatedVisibility(
            visible = page != null,
            enter = slideInHorizontally(tween(280)) { it / 3 } + fadeIn(tween(220)),
            exit = slideOutHorizontally(tween(220)) { it / 3 } + fadeOut(tween(180)),
        ) {
            // the page covers the tabs, so it also has to stop taps from reaching them
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } }) { shown?.let { PageHost(it) { Ui.page = null } } }
        }
    }

    when (val sh = Ui.sheet) {
        null -> {}
        Sheet.Menu -> MenuSheet { Ui.sheet = null }
        Sheet.NewAlarm -> NewAlarmSheet { Ui.sheet = null }
        Sheet.Design -> DesignSheet { Ui.sheet = null }
        Sheet.CustomColor -> CustomColorSheet { Ui.sheet = null }
        Sheet.Background -> KeepAliveSheet { Ui.sheet = null }
        is Sheet.Detail -> SessionSheet(sh.s) { Ui.sheet = null; Hub.clearSummary() }
    }
}

@Composable
private fun Tabs() {
    Column(Modifier.fillMaxSize().background(PB.Backdrop).systemBarsPadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AnimatedContent(
                targetState = Ui.tab, label = "tab",
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(tween(260)) { it / 5 * dir } + fadeIn(tween(200))) togetherWith (slideOutHorizontally(tween(200)) { -it / 5 * dir } + fadeOut(tween(120)))
                },
            ) { t ->
                when (t) { 0 -> HomeTab(); 1 -> ChargingTab(); 2 -> HealthTab(); 3 -> UsageTab(); else -> HistoryTab() }
            }
        }
        BottomBar()
    }
}

/** The five tab buttons are a little narrower than the default 54 dp so that they and the plus button fit on a 360 dp phone. */
private val NAV_W = 46.dp

@Composable
private fun BottomBar() {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp).shadow(3.dp, RoundedCornerShape(30.dp)).clip(RoundedCornerShape(30.dp)).background(PB.Card).padding(6.dp),
        horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically,
    ) {
        NavItem(PmIcons.Home, "Home", Ui.tab == 0, NAV_W) { Ui.tab = 0 }
        NavItem(BIcons.Charging, "Charging", Ui.tab == 1, NAV_W) { Ui.tab = 1 }
        Box(Modifier.bouncy { Ui.sheet = Sheet.NewAlarm }.size(54.dp, 46.dp).clip(RoundedCornerShape(23.dp)).background(PB.Brand), contentAlignment = Alignment.Center) {
            Icon(BIcons.Plus, "New alarm", Modifier.size(24.dp), PB.OnAccent)
        }
        NavItem(BIcons.Heart, "Health", Ui.tab == 2, NAV_W) { Ui.tab = 2 }
        NavItem(BIcons.Bars, "Usage", Ui.tab == 3, NAV_W) { Ui.tab = 3 }
        NavItem(BIcons.History, "History", Ui.tab == 4, NAV_W) { Ui.tab = 4 }
    }
}
