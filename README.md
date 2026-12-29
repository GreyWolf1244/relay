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

## What's new in 1.1.0: Relay on the watch

A **Wear OS companion app** (module `:wear`, same applicationId `com.greywolf.relay`, same release key; minSdk 30, Compose for Wear OS) and a new action **Notify watch** (category **Watch** in the block picker, template **Battery on your wrist**).

- **Notify watch**: title, text (`{variables}` work), vibration (short / long / double / none), icon (10), color (6), optional Dismiss button and an optional **Run rule** button that asks the phone to run any rule (with that rule's conditions).
- **Links** (phone tries them in this order):
  1. **Wearable Data Layer** (`MessageClient` / `CapabilityClient`): Bluetooth when the watch is near, Wi-Fi/cloud through Google when it isn't. Only reaches the watch when it's paired to *this* phone in Galaxy Wearable.
  2. **Wi-Fi link** (PIN pairing): the watch shows a 6-digit PIN, the phone types it (ECDH P-256 + PIN-confirmed keys; the watch only reveals its confirm after the phone's checks out; 5 tries per PIN, PIN lasts 3 min). Messages are AES-256-GCM sealed with the paired key, with direction, timestamp (±10 min) and one-time nonces. Found by NSD (`_relaylink._tcp`) or by typing the address the watch shows. Works when the watch is paired to another phone (e.g. a parent's), as long as both are on the same Wi-Fi and the watch's **Wi-Fi link** is on.
  3. Otherwise the phone **queues** it and retries (20 s, 1, 2, 5, 10 min, then every 15 min, for 6 h; right away when the watch says hello). Every result is in the Activity log: delivered via Bluetooth / Wi-Fi / cloud, queued, delivered later, or gave up.
- **Phone: Settings › Watch**: connection and which link is in use, Send test, Pair with PIN / Unpair, queue (Retry now / Clear), watch app version vs the latest on its Uplink channel.
- **Watch app**: status pill (Bluetooth / Wi-Fi / cloud / not connected), recent notifications (tap for detail and buttons), real Wear notifications on a channel per vibration, Pair with PIN screen (big PIN, countdown ring, address), Wi-Fi link switch, Updates. A **tile** ("Relay link") shows the connection.
- **Watch updates**: the watch app has its own Uplink channel (`Uplink - Relay Watch`). Installing from the watch needs "Install unknown apps", which Galaxy Watch has **no screen for**: grant it once from Bugjaeger (`appops set com.greywolf.relay REQUEST_INSTALL_PACKAGES allow`). Without it, the phone's Watch screen shows when the watch app is out of date and the watch is updated the same way as the first install. *Not yet tried on a real Galaxy Watch.*

### Watch first install (no computer): see `WATCH_SETUP.md`

### Wi-Fi link limits (honest)
- Wear OS turns Wi-Fi off while Bluetooth is up; the Wi-Fi link asks for Wi-Fi to stay on (foreground service), which costs battery. It's off until you pair with a PIN; switch it off on the watch any time.
- Some routers (guest / "AP isolation") hide devices from each other: then neither NSD nor the address works, and only the Data Layer link can reach the watch.
- PIN pairing resists eavesdroppers and devices posing as the phone (5 online guesses of a 6-digit PIN). It isn't a full PAKE: a device on the same network posing as the *watch* while you type the PIN could try to guess it offline within ~20 s. Pair at home.
- The Data Layer can't reach a watch that's paired to someone else's phone; that's what the Wi-Fi link is for.

## Code map
- `core/` pure Kotlin (unit-tested): `Model.kt` (Block / Cond / Step / Rule + tree edits), `Catalog.kt` (every block: params, permissions, sentence), `Engine.kt` (Evaluator, Triggers, Runner, Interp, PinHash, Decide), `Json.kt`, `Templates.kt`.
- `engine/` Android: `RelayService` (foreground service + receivers/callbacks), `RelayEngine` (decides, runs, logs, schedules exact alarms), `AndroidPerformer` (actions), `Services.kt` (boot, alarms, accessibility, notification listener, QS tile, shortcut activity), `Perms.kt`, `Device.kt`.
- `lock/LockOverlay.kt` the PIN lock window. `data/Store.kt` JSON files in app storage.
- `ui/` Compose: Rules, Activity, Settings, rule editor, block picker, block settings, permissions wizard, lock screen, Updates, Watch (+ Pair with PIN sheet).
- `engine/WatchLink.kt` phone side of the watch link (send order, queue/retry, status, PIN pairing, Wi-Fi server for watch → phone "Run rule"); `PhoneWearListener` (Data Layer messages from the watch).
- `link/` (shared module): `Protocol.kt` (paths, WatchNote, Hello, codecs), `LinkCrypto.kt` (PIN pairing, Sealer, Frames, Retry), `LanLink.kt` (NSD + socket server/client, WifiKeeper), `DataLayer.kt` (+ PairStore). Unit tests: `link/src/test/.../LinkTest.kt`.
- `wear/` the watch app: `WatchHub` (state), `Notifier` (+ NoteActionReceiver, PhoneLink), `Services.kt` (WearApp, RelayWearListener, LanService, BootReceiver), `StatusTile`, `ui/WearUi.kt`.

## Build
The Hark sandbox (aarch64, low RAM) compiles Kotlin and runs the JVM unit tests, but R8 and Robolectric screenshots need CI:
- Local: `./build.sh :app:compileDebugKotlin :wear:compileDebugKotlin` / `./build.sh :app:testDebugUnitTest --tests '*EngineTest*' --tests '*ModelTest*' :link:testDebugUnitTest` (shared toolchain, `env.sh`, localproxy). The shell times out at 2 min: run long builds with `./bg.sh <tasks>` and read `build.log`.
- CI (GitHub Actions, `.github/workflows/ci.yml`): unit tests (app, Uplink, link), Roborazzi screenshots (phone + round watch), unsigned R8 release APKs for phone and watch; everything is force-pushed to the `ci-out` branch (watch outputs under `wear/`).
- Sign the CI APK: `apksigner sign --ks keystore/relay-release.jks --ks-key-alias relay --out release/Relay-X.Y.Z.apk app-release-unsigned.apk` (passwords in `keystore/relay-release-passwords.txt`; CI's APK is already zipaligned).

## Release key (keep forever)
`keystore/relay-release.jks` (alias `relay`), **not in git**. Every update must be signed with it or Uplink and Android refuse it.
Signer SHA-256: `f1185ae61a2fa433f4795f1f4ced60d9f9b73ae1c41e03880bc2fc11e1fbd761` (baked into `UPLINK_SIGNER_SHA256` in `app/build.gradle.kts`).

## Releases
- **1.0.0** (versionCode 1, Dec 29, 2026, commit 4d26d52): `release/Relay-1.0.0.apk` (1.87 MB, sha256 210e8bec…4c9f), published through Uplink.
  Drive (anyone with the link): https://drive.google.com/file/d/1vlbdFlPSB6OEqTocNBMiivPbS7BGdTH0/view . Not yet tried on the phone.

- **1.1.0** (versionCode 2, Dec 29, 2026, commit 544565a): watch companion + Notify watch. `release/Relay-1.1.0.apk` (2.19 MB, sha256 8f39e449…3050), published through Uplink.
  Drive: https://drive.google.com/file/d/1zWmzy0T3yHUcfArUMGRlYJW-uR9v1tD7/view
- **Watch 1.0.0** (versionCode 1, same commit): `release/Relay-Watch-1.0.0.apk` (3.30 MB, sha256 3a10da4d…c490), published on the watch's Uplink channel.
  Drive (anyone with the link): https://drive.google.com/file/d/1WA9N3EBhnA9jwiSR0Jho6oV_VG2ziyKL/view . First install: `WATCH_SETUP.md`.

## Uplink (in-app updates)
Watch app channel ("Uplink - Relay Watch"): folder `1rM2gkCcZCg8VUoiDdaSFlAts_afCK7gw`, manifest `1NNsyi71cJVa3VOr3YlEF9im-5smgPwc_` (same signer). Publish a watch release with `./publish_watch.sh release/Relay-Watch-X.Y.Z.apk "note"` (bump `versionCode` in `wear/build.gradle.kts`; the phone reads this manifest to say when the watch is out of date).

Same module and wording as Ebb: Settings › Updates (Uplink), **Check uplink**, "Incoming transmission" card on Rules.
- Drive folder "Uplink - Relay": `1jDMRE3NhIcQozLEwxw-jvD1DPou3wd50`
- Manifest (public, rewritten in place): `1c4IxNuwMLfjxKg8VX7FCFSzo9X7eF2mn`
- Publish: bump versionCode/versionName → push → sign the ci-out APK → `./publish_update.sh release/Relay-X.Y.Z.apk "note" "note"` (needs gws on fyrefox.drew@gmail.com).

## Screenshots
`./gradlew :app:recordRoborazziDebug --tests '*ScreenshotTest*'` → `app/build/screenshots/`; watch (round, 227 dp): `./gradlew :wear:recordRoborazziDebug --tests '*WearScreenshotTest*'` → `wear/build/screenshots/` (CI: `ci-out` branch, watch under `wear/`). Copies per release in `screenshots/<version>/` (1.1.0: phone 11–18, `watch/w01–w07`).
