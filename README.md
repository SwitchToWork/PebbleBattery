# Pebble Battery

A native Android app (Kotlin, Jetpack Compose) with the Battery Guru feature set, built in the Pebble design language from `pebble-downloads-source.zip`.
"Pebble Battery" is a placeholder name. The package is `com.pebble.battery`, and the app name is one string in `app/src/main/res/values/strings.xml`.

> **Read this first: this code has never been compiled.**
> It was written without an Android SDK, so nobody has run Gradle on it, installed it on a phone, or seen it on a screen. The pictures from the prototype step were mockups drawn from the zip's real colour tokens, not screenshots of this app.
> What has been checked: the pure-Kotlin logic in the `Core*.kt` files is compiled and tested on a plain JVM (673 checks, see below), and every file passes a Kotlin syntax check plus a cross-reference script (`tools/xref.py`, `tools/members.py`).
> Expect a few compile errors on the first build, mostly Compose parameter names or imports. The `Build` workflow in `.github/workflows/build.yml` is meant to be that first compile; read its log and fix what it reports. The core logic and the app's structure should not need to change.

## What is taken from the zip

| From the zip | Where it ends up |
|---|---|
| Colour tokens `PB.*`, 6 themes, 8 accents, device colours | `Theme.kt` |
| `SoftCard`, `IconPill`, `Segmented`, `PBSwitch`, `Ring`, `NavItem`, `StatBox`, `PebbleSheet`, `ThemeTile`, `AccentRow` | `Common.kt` |
| Panel kit: `PanelGroup`, `PanelRow`, `PanelToggle`, `PanelControl`, `Tile`, `BigButton`, `Stepper`, `SmallButton` | `Panel.kt` |
| `bouncy`, `staggerIn` motion | `Motion.kt` |
| Pebble icon set (24 px grid, 2 px round stroke) | `PmIcons.kt` |
| Splash choreography, pebble mark, launcher icon, OneGitSans font | `Splash.kt`, `res/` |

Added for this app and drawn to match: `BIcons.kt` (battery icons), `Charts.kt` (smooth line chart, bars, rings), `Parts.kt` (page scaffold, tags, rows).

## Features

Everything is unlocked. There are no ads and no purchases.

| Battery Guru feature | Where | How it works | Limits |
|---|---|---|---|
| Level, state, charger type, live mA, watts, volts | Home, Charging | battery broadcast and `BATTERY_PROPERTY_CURRENT_NOW` | Some phones report current in the wrong unit or sign. Settings has "Current unit" and "Charging shows as" |
| Charging speed label | Charging | thresholds on watts and plug type | A label, not a measurement |
| Time to full | Home, Charging | learned from your own charge curve | Needs a few charges before it is good |
| Charge score 0 to 100 | Charging, History | own formula (speed, heat, steadiness) | Battery Guru's formula is not public, so scores will not match theirs |
| Charge and discharge history, summary after unplug, charger comparison | History, summary sheet | sessions recorded by the monitor service | Records only while the service runs |
| Battery health: estimated mAh, %, capacity lost, wear per cycle, confidence | Health | charge counter change divided by level change over large charges | An estimate. Design capacity is typed in at setup because most phones do not expose it |
| Cycle count | Health | the phone's own count on Android 14+ when the maker provides it, otherwise estimated from charge totals | The screen says which one you are looking at |
| Screen on, screen off, awake, deep sleep | Home, Usage | screen receiver, `elapsedRealtime - uptimeMillis` | Measured from install onward |
| Drain rate, time left, overnight drain | Home, Usage, Reports | recent drain average, screen-off windows | none |
| Per-app battery use | Usage | foreground time from Usage access, shared across the measured drain | **An estimate**, always shown with "≈". Android does not give normal apps exact per-app mAh |
| Temperature: live, 24 h, min, avg, max | Temperature | battery sensor | Battery sensor only, not the CPU |
| Alarms: full, level, low, critical, hot, cold, fast drain; quiet hours, volume, vibrate | Alarms, New alarm | monitor service and notifications | Charge-level alarms warn only. No app can stop charging |
| Number in the status bar | Alarms | ongoing notification whose small icon is drawn per number | Shows in the notification area, not in the system battery icon |
| Weekly summary, PDF and CSV export | Reports, History | `PdfDocument`, files saved through the system file picker | none |
| Encrypted backup and restore | Backup | PBKDF2-SHA256 (120,000 rounds) + AES-256-GCM | A lost passphrase cannot be recovered |
| 11 home-screen widgets, each in three sizes (default, 2 × 1, 1 × 1; 31 widgets in the launcher's list) | Widgets | drawn by the app with the same palette as the app | About every 10 seconds while the screen is on, once a minute otherwise. Launchers do not allow per-second widget updates |
| Always-on screen | Always-on | an activity the app opens: dark, dimmed, pixel-shifted, keeps the display on | **Not Android's own always-on display.** It costs more power than the real one and only runs while it is open. Best on AMOLED |
| Floating overlay | Overlay | `TYPE_APPLICATION_OVERLAY`, not touchable | Needs "Display over other apps" |
| Bluetooth device battery | Devices | connected devices' reported battery level | Uses a hidden Android call through reflection. Devices that do not report a level show "not reported", and some phones may report none |
| Wakelock monitor | Wakelocks | parses `dumpsys batterystats` | Needs a one-time grant over ADB (below). Which permission your phone wants was not confirmed on a device |
| Themes and accents, and any custom colour | Settings | the zip's themes and accents | none |
| **Battery info** page: Last 24 hours or Since unplug, time left (total, active, idle), level as line or bars with a dotted forecast, timeline of screen on, screen off, deep sleep, awake and charging | Menu, Battery views; Home, Quick views | from the stored readings; the forecast follows the current average drain | The forecast is an estimate, drawn faint and dotted so it is not mistaken for readings |
| **Battery level** page: big chart, pinch to zoom, drag to move, ranges All, 7d, 24h, 6h, 1h, lowest, average, highest | Menu, Battery views | the stored readings of the last 7 days | The average is weighted by time |
| **Session** page: Charging or Discharging since the last plug or unplug, total, screen-on and screen-off time each with charge used or added and the rate in %/h and mA, deep sleep and held awake, time split | Menu, Battery views; Home | the same figures as the notification | Needs a couple of minutes of data before a rate shows |
| **Electric current** page: live mA, watts and volts, chart over 1m, 10m, 1h or 6h, average, minimum, maximum | Menu, Battery views; Home | a point (the mean of 5 seconds) is saved to a file as it is finished and kept for 6 hours, so the chart is the same after the app is reopened or the system stopped it. The time window is fixed and the scale fits the data (a discharge goes down from 0). Older than the file reaches, the stored readings fill in | Readings jump from second to second; the average is the figure to read. A stretch in which the app was not running has no points, and the line joins across it |
| **History tab** (the fifth button in the bottom bar): every charge and discharge, newest first, in day groups, in the layout of Battery Guru-style trackers: "Used for 1h 59m" or "Charged for 48m", "-37% • 1,850 mAh", "57% at 07:50 → 30% at 08:49", and a thin bar over the level range. Filters All, Charging, Discharging and 7 days, 30 days, All time. Totals, average drain and how long a full battery lasts, average charging speed, a bar chart per day, charging habits and records. A tap opens the session with its chart, share and CSV | tab 5; the older History page stays in the Menu | `CoreHistory.kt` (tested) groups and adds up the recorded sessions. A **Verified charge** tag means the phone's own charge counter measured the charge from plug-in to unplug (5 minutes and 5 points at least) and the mAh agrees with the points for the battery's size (a third either way). Habits need 3 charges; time at 100% on the charger comes from the stored readings of the last 7 days | The Verified tag says the numbers agree with each other, not that they are exact. A session over midnight is split between the two days by time in the chart |
| **Keep the monitor running**: how much of the last 24 hours the app was actually watching, the silences it found with times, and the switches to change (Settings, Recording; a card on Home when a silence of 30 minutes or more is found) | Settings (Recording), Home card, Diagnostics ("Was the app watching?") | `CoreCoverage.kt` (tested). A silence is 10 minutes or more without a stored reading. The page opens Android's background-use prompt, and on Xiaomi, Redmi and POCO phones the Autostart and Battery saver pages | The app cannot turn these switches on itself. Which settings page opens was not confirmed on a device; it falls back to the app's settings page |
| **Custom accent colour**: the last circle in the accent row opens a picker (hue, saturation and brightness bars, a hex box, ten starting colours, a live preview) | Settings, Look | `CoreColor.kt` (tested). A colour that would hardly show against the cards (pale yellow on white, navy on a dark card) is moved a little lighter or darker, and the preview says so | The picker was not seen on a screen |
| **Quick views** on Home: Battery info, Remaining, Current session, Battery health, Electric current, Active drain, Idle drain | Home, below the level chart | read from the same state as everything else | none |
| **Diagnostics** | Menu, Battery views | every raw number from the phone next to what the app made of it, and the sum behind each rate; Copy puts it all on the clipboard | The battery files list shows what this phone lets apps read |
| **In-app updates** | Updates | GitHub Releases of this repo (below) | Only installs if every release is signed with the same key |
| Anonymous screen-on comparison with other phones | not included | would need a server | Left out on purpose |

### Phone quirks the app corrects

Phones disagree about the units they report. The app checks every reading against what a phone can physically do, and it also repairs readings saved by an earlier build.

- **Voltage** may come as micro-volts (3,850,000) or whole volts. It is converted to milli-volts. Without this every power figure is 1000 times too big (a phone showed 2097 W).
- **Current** may come as micro-amps (most phones) or milli-amps, and with either sign. A value of 20,000 or more can never be milli-amps. If you pick a unit in Settings that gives an impossible number, the pick is ignored for that reading.
- **Charge counter** (used for health and the per-screen mAh) may come as milli-amp-hours. It is compared with your design capacity and corrected when it is off by exactly 1000.

If a number still looks wrong on your phone, Settings has "Current unit", "Charging shows as" and "Two-cell battery".

### Live values

While the screen is on, the monitor service takes a reading every second. The app's screens, the notification and the overlay show it at once, and the times (screen on, deep sleep and so on), drain rates, time left and the 10-minute current chart are recalculated every second. With the screen off the per-second loop stops, because waking the phone every second would stop it from reaching deep sleep and would drain the battery. Readings are then taken at the sampling interval in Settings. If the monitor service is not running, the open app takes the per-second readings itself.
Current and charge counter are live from Android. Voltage and temperature in Android's battery broadcast only change about once a minute, so the app also reads the battery's own files (`/sys/class/power_supply/battery/voltage_now` and `temp`) when the phone lets an app do that. If it does not, those two update about once a minute and everything else is still live.

The drain figures use the same labels everywhere: **Average** (last 24 hours), **Active** (screen on) and **Idle** (screen off). The app, the notification and the widgets read the same values, and the notification is built after the new figures are worked out.

#### How Active, Idle, Average and time left are worked out

All of it is in `CoreRates.kt`. For a window of time on battery (this discharge since you unplugged, and the last 24 hours) the app adds up the time with the screen on and off, the charge used, and the battery points used.

- **Charge used** comes from the battery's charge counter when it moves in small steps. A few phones update it in big jumps (a drop of 50 mAh at once); then the current readings are added up over time instead. With neither, only the 1% level steps are left.
- **Percent per hour** is the charge used divided by the battery's size (estimated from your charges, or the size you typed in), divided by the hours. This has no 1% steps, so it settles within a couple of minutes. With level steps only it needs ten minutes and at least one step.
- **Active and Idle** use this discharge when it has enough data (2 minutes with the screen on, 10 with it off), otherwise the last 24 hours. The Home tab and the notification say which one. The "Screen on 21m 52s, -2.8%" lines and the "Active 7.7%/h" line come from the same window, so they agree: 2.8% in 21m 52s is 7.7%/h.
- **Average and time left** use the last 24 hours (unplugged time only), so one heavy hour does not decide how long the battery lasts. Time left is the level divided by that average.
- A figure is left as "measuring…" instead of showing a wild number from too little data.

If a figure still looks wrong, open Menu, Battery views, Diagnostics. It shows the raw reading from the phone, how it was read (micro-amps or milli-amps, sign), the voltage, the charge counter, the battery size used, and the sum behind each rate.

#### When the system stops the app

Some phones stop background apps without telling you (Xiaomi, Redmi and POCO with HyperOS or MIUI do it by default unless Autostart is on and the battery saver says "No restrictions"). While the app is stopped nothing is recorded. When it wakes up:

- A **discharge carries on** if nothing says the phone was charged meanwhile: still unplugged, the level did not go up, the charge counter did not go up, and less than 3 days passed. Before this, a silence of 20 minutes ended the session, so "since unplug", the rates and the notification started again from the moment the app woke up and showed only those few minutes. A charge is never carried over a silence, because the cable may have been pulled in it.
- The silence counts as screen off and the phone's own clocks split it into deep sleep and awake. Only two minutes after a screen-on reading are assumed to be screen-on (`ScreenGap`), because while the screen is on a reading is stored at least every 5 minutes.
- The silence is listed in Diagnostics and on the "Keep the monitor running" page, with its start and end.

What the screen did during a silence is not known, so a long silence's screen-on time is an underestimate if the phone was used in it.

### Notification

The ongoing notification follows Voltly's layout. Collapsed: level, state and time left, then current, power and temperature. Expanded: screen on and screen off time with the percent and mAh each used, deep sleep and held-awake time, the drain rate while active, and the time left when used actively or idle ("measuring…" until there is enough data). The numbers cover the running discharge or charge since it began, and refresh every second while the screen is on. The session is the one the phone is in *now* (`LiveSession` in `CoreSessions.kt`): the recorder waits 5 minutes before it believes a plug or unplug (a flickering cable would otherwise split sessions), and until now the notification showed the old session's figures for those 5 minutes after plugging in or unplugging. The figures now start again at the moment of the change. While charging it shows the charger, speed, how much has been added, and the time to full.

### Battery use of the app itself

The app is built to cost as little as it can while it keeps monitoring. None of this was measured on a phone; Diagnostics shows counts (readings, notification posts skipped, widget pictures sent or skipped) so you can see what it did.

- With the screen off nothing wakes the phone: readings come from the battery broadcast and an uptime-based timer, so the phone can reach deep sleep.
- Widgets: the app remembers which of the 31 widgets are on the home screen (re-checked every 10 minutes) instead of asking Android 31 times per refresh, and does not send a picture that is pixel-for-pixel the same as the last one. They refresh about every 10 seconds with the screen on and every 5 minutes with it off.
- Notification: an update with the same text is not posted again (it is re-posted every 30 seconds so a swiped-away one comes back); the "open the app" intent is built once.
- Screen off: repeated battery broadcasts within 5 seconds with nothing changed are ignored. The 15-minute backup worker skips its reading when the monitor read less than 5 minutes ago.
- The overlay does no work when it is off.
- The current history is appended to a small text file at most every 30 seconds, or when the screen goes off.

### Accuracy

- A reading can only be taken while the processor is awake, which is when the phone draws the most. On phones without a usable charge counter, the screen-off current is therefore weighted by how much of the time the processor was really awake (from the readings' own clocks) and the rest is counted at a sleep current of at most 8 mA. Without this, Idle was overestimated.
- **A rate must not slide between updates.** A charge counter that updates every 30 s (or in steps), or a level that moves in 1% steps, holds its value while the clock keeps running. A rate worked out as "charge so far ÷ time up to now" then falls every second until the next update, and jumps back when it comes. That was the Active figure that fell every second. Now the rates (Active, Idle, Average, time left) are measured over the part of the window between the first and the last update (`Rates.basis`, `RateCalc.window`; the older level-step estimate in `DrainEst` does the same), so they only change when something new was measured. The totals shown next to them (the time on screen, the charge used, "21m 52s, -2.8%") still cover the whole window and tick every second, so they can differ from the rate times the time by less than one update. To tell when the counter moved, the reading at that moment is also kept (when the screen is on, at most one per 10 s). Diagnostics says how much time the rates were measured over and how your phone's counter behaves (`GaugeProbe`: smooth, updating in steps, following the percent, or none).
- **A counter that lags the clock must not move charge from the screen-on time to the screen-off time.** Many phones update the charge counter only every 15, 30 or 60 s. When the screen is on for a short burst (30 to 90 s, the way a phone is really used) the counter has not yet caught up when the screen goes off, so the charge of the burst's last seconds appeared in the screen-off interval that follows. The 24 h average stayed right, but in a simulation of such use Active came out 10 to 45% too low and Idle 35 to 210% too high. Now each counter update is split over all the intervals since the previous update, in proportion to the current times the time (a screen-off interval counts at its awake-corrected current), so the charge goes to the time it was drawn in (`spread` in `CoreRates.kt`). The reading at which the counter moved is also the one that is stored, not whichever reading arrives when the 10 s wait is over, and a move still waiting when the screen goes off is stored then (`MoveTracker` in `CoreGauge.kt`, used by the Hub). In the same simulation Active is now within about 3% and Idle within about 15% (low) for every counter type, and within 1 to 3% for a counter that moves in 1 mAh steps. `tests/BurstTest.kt` fails with the old behaviour. This has not been tried on a real phone.
- **Two-cell phones read half.** Many phones with two cells (65 W charging and up) report one cell to Android, so the counter and the current, and with them mAh, mA, watts and health, come out about half (a 67 W charger shows 33 W). The Two-cell switch already fixed that, but it was easy to miss. Now the app compares the size the counter implies with the size the phone declares, and when it is steadily about half at every level (20 readings at 30 to 95%, `CellCheck` in `CoreGauge.kt`) it shows a card on Home and Health with a one-tap switch. It only suggests: a badly worn battery can look similar, and the switch is the reader's to turn on. History saved before the switch keeps its old values. `tests/CellTest.kt` (36 checks) covers the cases it must and must not fire for.
- **Phones with no charge counter** (current only) still rest on the assumed sleeping current for the screen-off part, so Idle (and with it the average) can read low on a phone that never really sleeps deeply. That is a limit of having only the current, not a measured error on your phone.
- **Short-interval current.** One stored reading every 48 s cannot follow a load that jumps between 400 mA and 1.6 A. When the current is what the charge figure is made of, the screen-on intervals are added up from the saved 5-second points (the same ones the Electric current chart uses) when they cover the interval. In the simulation of such a load this cut the error from about 30% to about 3%.
- A current reading above 10 A and a charge-counter jump of more than 10 A over 30 seconds or more are ignored as glitches.
- Percent figures divide by the battery's size: the one learned from your charges, else the one you typed in, else the one the charge counter implies at the current level. A fresh install has none of the first two. On the first start the app therefore takes the size the phone declares to Android (`SystemInfo.kt`, the power profile's `battery.capacity`, a hidden call by reflection) when you have not typed one; you can change it in Settings or Home. If the phone does not give it, percent figures can be off until you enter the size or have done a large charge. Diagnostics lists the typed size, the declared size, the one learned from charges and the one used. The declared size is what the battery was made with; a worn battery holds less, which is what Health shows.

### Wakelock permission

```
adb shell pm grant com.pebble.battery android.permission.DUMP
adb shell pm grant com.pebble.battery android.permission.BATTERY_STATS
```

The Wakelocks page shows these with a copy button. Try the first, then the second if the list stays empty. Without a grant the page explains this and shows nothing.

## Updates

**In the app.** Menu, Updates (or the banner on Home). The page asks `https://api.github.com/repos/SwitchToWork/PebbleBattery/releases`, compares the newest release tag with the installed `versionName`, and shows its notes. "Download and install" downloads the APK for your phone's CPU into the app's cache, checks that the size and SHA-256 match, and hands it to Android's package installer. Android asks for your confirmation, and the first time it also asks you to allow installing from this app.
A background check runs about once a day and posts a notification when there is a newer version (the Updates page has the switch). Pre-releases are off unless you turn them on there.
The repo it reads is the constant `DEFAULT_REPO` in `Model.kt`. The Updates page shows it and opens it on GitHub, but it cannot be changed from inside the app.

**Current state: the repository `SwitchToWork/PebbleBattery` had only a README and no releases when this was written, so the Updates page will say "No releases yet" until you publish one.**

### Publishing an update

1. Put this project in the repo.
2. Create a signing key once and keep it safe. Never commit it:
   `keytool -genkeypair -v -keystore release.jks -alias pebble -keyalg RSA -keysize 2048 -validity 10000`
3. In the repo, Settings, Secrets and variables, Actions, add four secrets:
   `KEYSTORE_BASE64` (`base64 -w0 release.jks`), `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
4. To release: raise `versionCode` and `versionName` in `app/build.gradle.kts`, commit, then tag it: `git tag v1.0.1 && git push origin v1.0.1`.
   The `Release` workflow refuses to run if the tag does not equal `v` + `versionName`.
5. The workflow builds `PebbleBattery-1.0.1.apk` and `PebbleBattery-1.0.1.apk.sha256` and publishes them as a GitHub Release. Releases whose tag contains a dash (`v1.1.0-beta1`) are marked pre-release.

**Signing matters.** Android installs an update only when it is signed with the same key as the installed app. A debug build, or a build signed with another key, cannot be updated by a release build. Uninstall it and install the release once. The app says so when the installer reports a signature conflict. If you lose `release.jks`, existing installs can never be updated again.

If the repo is private, the app cannot read it (it sends no login). Keep it public, or change `DEFAULT_REPO` to a public one.

## Building

- Android Studio (Ladybug or newer) with JDK 17: open the folder and sync. No Gradle wrapper is included, so let Studio set one up (Gradle 8.9 or newer; the workflows use 8.10.2).
- Debug APK: `gradle :app:assembleDebug`. Release without the secrets falls back to the debug key, which is fine for trying it on your own phone.
- Versions: Kotlin 2.0.21, Compose BOM 2024.10.01, AGP 8.7.2, minSdk 26, compile and target 35.

## Tests

`bash tests/run.sh` compiles the pure `Core*.kt` files with the Kotlin compiler and runs every `tests/*Test.kt`: `CoreTest` (123), `UpdateTest` (23), `RateTest` (40), `InsightTest` (51), `LiveTest` (14, the notification reset), `HistoryTest` (87), `CurrentTest` (40, the saved current history and the chart scale), `GapTest` (31, silences and coverage) and `ColorTest` (25) `CellTest` (36, the two-cell suggestion), `BurstTest` (142, short screen-on bursts on counters that update every 15, 30 or 60 s, in 1 mAh steps or smoothly: Active and Idle against what the simulated battery really drew; `MoveTracker`), and `LiveRateTest` (61, the Hub's second-by-second step for eight kinds of phone counter: Active must settle within 8% of the true figure, hold still between updates and not slide; Idle after hours with the screen off; the counter probe; the level-step estimate). `tests/bench.sh` times the per-second step on a desktop JVM (not on a phone). The first group covers (version comparison, release parsing, asset choice, checksum, backup crypto, sessions, alarms, health and drain maths, reports; `RateTest` simulates a phone second by second with a known drain and checks the Active, Idle and mAh figures against the truth for a smooth charge counter, a coarse one, and level steps only; `InsightTest` covers the timeline, zoom and pan, forecast bars and the session figures). It needs a Kotlin compiler and a JVM. Nothing in it touches Android or Compose.
`python3 tools/xref.py` and `python3 tools/members.py` are the heuristic cross-reference checks. They read text, not types, so they print some false positives (they are noted in the script comments) and cannot replace a compile.

## Permissions the app asks for, and why

Notifications (alarms, charge summary, number in the status bar, update notice). Foreground service (the monitor). Usage access (per-app estimate, screen-on from events). Display over other apps (overlay and the automatic always-on screen). Notification access (media controls on the always-on screen). Nearby devices (Bluetooth battery levels). Install unknown apps (in-app updates, asked by Android the first time). Internet (the update check only). Ignore battery optimisation (keeps the monitor alive). DUMP and BATTERY_STATS are not granted by an install; see above.

Nothing leaves the phone except the update check to GitHub. History is stored in the app's own folder and is removed when the app is uninstalled, unless you made a backup.

## Layout

See `docs/ARCHITECTURE.md`.
