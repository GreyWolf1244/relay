# Relay

Android automation for Daniel's phone (OnePlus 6T, Android 11, no root), like Tasker / MacroDroid / Automate.
Kotlin + Jetpack Compose (Material 3), dark-first, package `com.greywolf.relay`, minSdk 26, targetSdk 34.

**A rule = Triggers (any of) → Conditions (nestable ALL / ANY groups, each can be NOT) → Actions (in order, with If / Else, Wait, Stop and variables).**
Rules can be switched on/off, duplicated, test-run, pinned to the home screen, and every wake-up is written to the Activity log with why it ran or was skipped.

## What's in 1.0.0

| | |
|---|---|
| Triggers (14) | Bluetooth connects / disconnects (paired device or any), Wi-Fi connects / disconnects (SSID or any), Wi-Fi turned on/off, charger plugged/unplugged, battery crosses % (once per crossing), time of day + days, headphones (wired/USB/BT audio), screen on / off / unlocked, app opened / closed (accessibility), notification from app (+ text match), phone starts up, shortcut / quick-settings tile |
| Conditions (11) | Bluetooth device connected, Wi-Fi on/off, on SSID, charging, battery range, time window (crosses midnight) + days, headphones, ringer mode, screen state, media playing, variable compare (= ≠ > < contains) |
| Actions (19 + If/Else) | notification, flashlight on/off/toggle, media play/pause/toggle/next/previous, volume per stream, ringer mode, Do Not Disturb, PIN lock screen, open app, open link, vibrate, toast, speak (TTS), brightness / auto, Wi-Fi panel, Bluetooth settings, HTTP GET/POST (reply → variable), set variable (set/add/clear), wait, stop |
| Templates (6) | Car mode, Bedtime lock, Headphones → music, Low battery saver, Leaving home Wi-Fi, Flashlight button |

Text fields accept `{battery}`, `{time}`, `{ssid}` and `{any_variable}`.

### Limited by Android (said honestly in the app)
- **Wi-Fi / Bluetooth on/off:** since Android 10 (and for apps targeting 13+) apps can't switch them without root. The actions open the Wi-Fi panel / Bluetooth settings for a one-tap flip.
- **Wi-Fi network names** need Location (and "Allow all the time" for background) with location services on: Android's rule.
- **Open app / open link from the background** is only allowed when Relay has "Display over other apps".
- **PIN lock** is an overlay (accessibility overlay when that service is on, otherwise "Display over other apps"): swallows Back, stays over Home/Recents, comes back after the app is killed or the phone restarts, 5 wrong tries → 30 s wait, optional auto-unlock, **Emergency call always on screen** (steps aside 3 min). It can't cover the notification shade, and Safe mode bypasses it (that's also the way out if the PIN is forgotten). PIN stored only as salted PBKDF2.
- **Ringer silent / DND** need Do Not Disturb access; brightness needs Modify system settings.
- OnePlus battery management can kill background apps: the permissions wizard's last page walks through the exemption, Recents lock and Advanced optimization.

## Code map
- `core/` pure Kotlin (unit-tested): `Model.kt` (Block / Cond / Step / Rule + tree edits), `Catalog.kt` (every block: params, permissions, sentence), `Engine.kt` (Evaluator, Triggers, Runner, Interp, PinHash, Decide), `Json.kt`, `Templates.kt`.
- `engine/` Android: `RelayService` (foreground service + receivers/callbacks), `RelayEngine` (decides, runs, logs, schedules exact alarms), `AndroidPerformer` (actions), `Services.kt` (boot, alarms, accessibility, notification listener, QS tile, shortcut activity), `Perms.kt`, `Device.kt`.
- `lock/LockOverlay.kt` the PIN lock window. `data/Store.kt` JSON files in app storage.
- `ui/` Compose: Rules, Activity, Settings, rule editor, block picker, block settings, permissions wizard, lock screen, Updates.

## Build
The Hark sandbox (aarch64, low RAM) compiles Kotlin and runs the JVM unit tests, but R8 and Robolectric screenshots need CI:
- Local: `./build.sh :app:compileDebugKotlin` / `./build.sh :app:testDebugUnitTest --tests '*EngineTest*' --tests '*ModelTest*'` (shared toolchain, `env.sh`, localproxy).
- CI (GitHub Actions, `.github/workflows/ci.yml`): unit tests, Uplink tests, Roborazzi screenshots, unsigned R8 release APK; everything is force-pushed to the `ci-out` branch.
- Sign the CI APK: `apksigner sign --ks keystore/relay-release.jks --ks-key-alias relay --out release/Relay-X.Y.Z.apk app-release-unsigned.apk` (passwords in `keystore/relay-release-passwords.txt`; CI's APK is already zipaligned).

## Release key (keep forever)
`keystore/relay-release.jks` (alias `relay`), **not in git**. Every update must be signed with it or Uplink and Android refuse it.
Signer SHA-256: `f1185ae61a2fa433f4795f1f4ced60d9f9b73ae1c41e03880bc2fc11e1fbd761` (baked into `UPLINK_SIGNER_SHA256` in `app/build.gradle.kts`).

## Releases
- **1.0.0** (versionCode 1, Dec 29, 2026, commit 4d26d52): `release/Relay-1.0.0.apk` (1.87 MB, sha256 210e8bec…4c9f), published through Uplink.
  Drive (anyone with the link): https://drive.google.com/file/d/1vlbdFlPSB6OEqTocNBMiivPbS7BGdTH0/view . Not yet tried on the phone.

## Uplink (in-app updates)
Same module and wording as Ebb: Settings › Updates (Uplink), **Check uplink**, "Incoming transmission" card on Rules.
- Drive folder "Uplink - Relay": `1jDMRE3NhIcQozLEwxw-jvD1DPou3wd50`
- Manifest (public, rewritten in place): `1c4IxNuwMLfjxKg8VX7FCFSzo9X7eF2mn`
- Publish: bump versionCode/versionName → push → sign the ci-out APK → `./publish_update.sh release/Relay-X.Y.Z.apk "note" "note"` (needs gws on fyrefox.drew@gmail.com).

## Screenshots
`./gradlew :app:recordRoborazziDebug --tests '*ScreenshotTest*'` → `app/build/screenshots/` (CI: `ci-out` branch). Copies per release in `screenshots/<version>/`.
