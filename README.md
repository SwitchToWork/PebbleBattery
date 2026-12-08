# Pebble Battery

A native Android app (Kotlin, Jetpack Compose) with the Battery Guru feature set, built in the Pebble design language from `pebble-downloads-source.zip`.
"Pebble Battery" is a placeholder name. The package is `com.pebble.battery`, and the app name is one string in `app/src/main/res/values/strings.xml`.

> **Read this first: this code has never been compiled.**
> It was written without an Android SDK, so nobody has run Gradle on it, installed it on a phone, or seen it on a screen. The pictures from the prototype step were mockups drawn from the zip's real colour tokens, not screenshots of this app.
> What has been checked: the pure-Kotlin logic in the `Core*.kt` files is compiled and tested on a plain JVM (145 checks, see below), and every file passes a Kotlin syntax check plus a cross-reference script (`tools/xref.py`, `tools/members.py`).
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
| 11 home-screen widgets | Widgets | drawn by the app with the same palette as the app | About every 10 seconds while the screen is on, once a minute otherwise. Launchers do not allow per-second widget updates |
| Always-on screen | Always-on | an activity the app opens: dark, dimmed, pixel-shifted, keeps the display on | **Not Android's own always-on display.** It costs more power than the real one and only runs while it is open. Best on AMOLED |
| Floating overlay | Overlay | `TYPE_APPLICATION_OVERLAY`, not touchable | Needs "Display over other apps" |
| Bluetooth device battery | Devices | connected devices' reported battery level | Uses a hidden Android call through reflection. Devices that do not report a level show "not reported", and some phones may report none |
| Wakelock monitor | Wakelocks | parses `dumpsys batterystats` | Needs a one-time grant over ADB (below). Which permission your phone wants was not confirmed on a device |
| Themes and accents | Settings | the zip's themes and accents | none |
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

The drain figures use the same labels everywhere: **Average** (last 24 hours), **Active** (screen on) and **Idle** (screen off). The app and the notification read the same values, and the notification is built after the new figures are worked out.

### Notification

The ongoing notification follows Voltly's layout. Collapsed: level, state and time left, then current, power and temperature. Expanded: screen on and screen off time with the percent and mAh each used, deep sleep and held-awake time, the drain rate while active, and the time left when used actively or idle ("measuring…" until there is enough data). The numbers cover the running discharge or charge since it began, and refresh every second while the screen is on. While charging it shows the charger, speed, how much has been added, and the time to full.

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

`bash tests/run.sh` compiles the pure `Core*.kt` files with the Kotlin compiler and runs `tests/CoreTest.kt` and `tests/UpdateTest.kt` (version comparison, release parsing, asset choice, checksum, backup crypto, sessions, alarms, health and drain maths, reports). It needs a Kotlin compiler and a JVM. Nothing in it touches Android or Compose.
`python3 tools/xref.py` and `python3 tools/members.py` are the heuristic cross-reference checks. They read text, not types, so they print some false positives (they are noted in the script comments) and cannot replace a compile.

## Permissions the app asks for, and why

Notifications (alarms, charge summary, number in the status bar, update notice). Foreground service (the monitor). Usage access (per-app estimate, screen-on from events). Display over other apps (overlay and the automatic always-on screen). Notification access (media controls on the always-on screen). Nearby devices (Bluetooth battery levels). Install unknown apps (in-app updates, asked by Android the first time). Internet (the update check only). Ignore battery optimisation (keeps the monitor alive). DUMP and BATTERY_STATS are not granted by an install; see above.

Nothing leaves the phone except the update check to GitHub. History is stored in the app's own folder and is removed when the app is uninstalled, unless you made a backup.

## Layout

See `docs/ARCHITECTURE.md`.
