# Architecture

Package `com.pebble.battery`, one flat folder (`app/src/main/java/com/pebble/battery/`), like the Pebble Downloads zip.
Kotlin 2.0.21, Compose BOM 2024.10.01, AGP 8.7.2, minSdk 26, compile and target 35.

## Layers

```
Core*.kt            pure Kotlin: no Android, no Compose. Compiled and tested on a plain JVM (tests/run.sh)
Model.kt            Settings (data class) and Prefs (SharedPreferences)
App.kt              Application and Hub, the one state holder
Store / Sampler / MonitorService / BootReceiver / Notifier / UsageReader / AlarmPlayer     Android integration
Theme / Common / Panel / Motion / Splash / PmIcons     the Pebble design kit, copied from the zip
BIcons / Charts / Parts                      pieces added for this app, in the same style
CoreRates / CoreInsight                      pure: one source for every drain rate; maths for the Insight pages (tested)
InsightPages / InsightCards / InsightCharts / InsightIcons / Diagnostics     Battery info, Battery level, Session, Electric current, Home quick views, Diagnostics
Screens / Tabs / Sheets / Setup / MainActivity / Pages / Pages2     the UI
Widgets / WidgetRender / WidgetSmall / Overlay / BtBattery / NotifListener / AodActivity / Wakelocks / PdfReport     extras
Updater / UpdateUi / CoreUpdate / CoreJson   in-app updates from GitHub Releases
```

UI and services talk to `Hub` only. Hub keeps its observable values (`rates1` for the running discharge, `rates24` for the last day, `capUsed`, `drain`, and so on) as Compose state (`mutableStateOf`), so composables read them directly and recompose when they change. Work runs on one worker thread inside Hub, and state is written back on the main thread.

## Data flow

1. `MonitorService` (foreground) listens for battery, screen and power broadcasts. `SampleWorker` (WorkManager, in `BootReceiver.kt`) covers the gaps when the service is not running.
2. `Sampler` turns a reading into a `Sample` (level, status, plug, mA, mV, temperature, charge counter, screen flag, uptime, realtime).
3. `Hub.onSample` stores it (`Store`, one text line per record, `CoreData.Codec`), feeds `SessionTracker` (charge and discharge sessions), runs `AlarmEngine`, updates the notification and refreshes widgets and the overlay.
4. Estimates (`CoreEstimate.kt`: health, time to full, drain, per-app share) are recomputed from stored samples and sessions after each new reading or on "Recalculate".
5. `Hub.onSample` also feeds `CurrentLog` (5-second means of the current); finished points are appended to `current.csv` and read back at start, so the Electric current chart survives a restart. `WorkStats` counts what the app itself does.
6. `Store` compacts old data: raw readings for 48 h, 5-minute buckets to 60 days, hourly to 2 years.

## Core files (all tested)

`CoreModel` (data classes), `CoreRates` (what the battery gave in a window, split by screen on and off; every rate, the time left and the notification's usage lines come from it; the rates are measured over `Rates.basis`, the window cut from the first update to the last, so they hold still between updates; a counter update is spread over the time since the previous one, so a lagging counter does not move the charge of a screen-on burst to the screen-off time after it), `CoreInsight` (timeline rows, level statistics, zoom and pan of a time axis, bars and forecast, session figures), `CoreFormat` (text), `CoreEstimate` (charge score, health, curve learning, time to full, drain, per-app allocation), `CoreSessions` (session state machine; bridges a discharge over a silence; `LiveSession` gives the session the phone is in now, ahead of the 5-minute debounce; `ScreenGap`), `CoreHistory` (History tab: filters, day groups, totals, per-day bins, verified charge, habits, records, average drain), `CoreCurrent` (the saved current history, merge of log and stored readings, chart scale), `CoreGauge` (what the phone's charge counter does: smooth, steps, follows the percent, none; `MoveTracker` decides which reading is stored because the counter moved), `CoreCoverage` (silences between readings; per-maker advice for keeping the monitor alive), `CoreColor` (hex, HSV, contrast, fitting a custom accent to a theme), `CoreAlarms`, `CoreData` (codec, compaction, CSV), `CoreHours` (hourly bins), `CoreReport`, `CoreWake` (`dumpsys batterystats` parser), `CoreCrypto` (backup: PBKDF2 + AES-256-GCM), `CoreBundle` (backup container), `CoreJson`, `CoreUpdate` (version compare, release parsing, asset choice, release-note text).

## UI

`Ui` (in `Screens.kt`) holds where you are: the tab (Home, Charging, Health, Usage, History), the open page and the open sheet. `Shell()` draws the tabs, slides pages over them, and shows sheets over that. Every page is `@Composable fun XPage(onBack: () -> Unit)`. Pages: Temp, Alarms, History, Reports, Widgets, Devices, Wakelocks, Aod, Overlay, Backup, Settings, Updates, Diagnostics, BatteryInfo, Level, Session, Current. Sheets: Menu, NewAlarm, Design, Detail (a session), CustomColor (the accent picker), Background (keep the monitor running). A notification can open a page through the intent extra `page` (`Ui.openByName`).

Widgets are one `ImageView` each (`res/layout/widget_image.xml`). `WidgetRender.bitmap` draws the picture with Canvas using the app palette at the size the launcher reports, so widgets match the app exactly. Each of the 11 kinds comes in three sizes (`WidgetSize` in `WidgetSmall.kt`): the default size it always had, 2 × 1 and 1 × 1. Temperature and Time left were already 2 × 1, so they only gain a 1 × 1. `WidgetSmall` holds the 2 × 1 and 1 × 1 drawings, laid out in a small design space (about 150 × 70 and 64 × 64) and scaled to the size the launcher reports. Every size is its own provider class (`Widget<Kind>Wide`, `Widget<Kind>Tiny`) with its own manifest receiver and `res/xml/widget_*` file, because Android sets a widget's cell size per provider.

Files (backups, CSV, PDF) go through the system file picker, so the app needs no storage permission.

## Updates

`Updater` calls `GET /repos/<DEFAULT_REPO>/releases?per_page=30`, picks the newest stable (or pre-release if allowed) tag with `CoreUpdate`, picks the APK for the phone's CPU, downloads it into `cacheDir/updates` while checking size, SHA-256 (from GitHub's asset digest or a `.sha256` file next to the APK) and the ZIP header, then installs it with a `PackageInstaller` session. Only github.com hosts are followed. A `UpdateWorker` checks about daily. The release workflow builds and signs the APK; see the README, "Publishing an update".

## Testing

`bash tests/run.sh` compiles the `Core*.kt` files and every `tests/*Test.kt` with the Kotlin compiler and runs them. Compose and Android code are not covered by tests. `tools/syn.sh` parses a file for syntax. `tools/xref.py` and `tools/members.py` are heuristic cross-reference checks (they read text, not types).
