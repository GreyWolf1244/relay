# Put Relay on your Galaxy Watch4 (no computer)

Wear OS can't install an APK by tapping it. Two ways, pick one:

## A. Universal Installer (easiest if it already installs apps on your watch)

Universal Installer (Play Store / F-Droid, by pass-with-high-score) has a phone app and a Wear OS app, and **Quick Drop** sends an APK from the phone to the watch with a short PIN.

1. **Phone:** download **Relay-Watch-1.1.0.apk** from https://drive.google.com/file/d/1g7PViOC5OiUvoWrcG58pbE5UC-7S2I7A/view (or Relay › Settings › Watch › Get Relay Watch APK). Install **Universal Installer** on the phone and on the watch (watch: Play Store on the watch, search "Universal Installer").
2. **Phone:** open Universal Installer › **Quick Drop** › **Drop APK** › pick **Relay-Watch-1.1.0.apk**. It uploads it (to Universal Installer's server, briefly) and shows a PIN.
3. **Watch:** open Universal Installer › **PIN** › type that PIN › it downloads › **Install**.
4. Open **Relay** on the watch and allow notifications. Then on the phone: Relay › Settings › **Watch** › **Send test**.

**Updates later:** when the phone's Watch screen says a new watch version is out, tap **Get Relay Watch … APK** there and repeat steps 2–3 (same signing key, so it updates in place and keeps your pairing).

> Universal Installer's watch app needs Android's "Install unknown apps" permission for *itself*. Universal Installer's own watch app says that on watches that hide that setting you grant it with `adb shell appops set app.pwhs.universalinstaller REQUEST_INSTALL_PACKAGES allow` (wireless debugging, e.g. from Bugjaeger, steps 2–6 below). If Universal Installer already installs apps on your watch, you're past that.

**Can Relay update itself on the watch instead?** Relay › Updates on the watch checks this for you:
- If your watch has an "Install unknown apps" screen for Relay, **Install** opens it once; switch on *Allow from this source*, come back, and later updates install right there.
- If the watch hides that screen (common on Galaxy Watch), Relay says "update with Universal Installer", and you use the steps above, or give Relay the permission once with step 8 below.
*Not tried on a real Galaxy Watch4 yet.*

## B. Bugjaeger (wireless debugging)

The phone installs it over Wi-Fi with **Bugjaeger** (free on the Play Store, has ads). After step 8, the watch updates itself from Relay › Updates.

**You need:** the phone that has Relay 1.2.0, the watch, and both on the **same Wi-Fi**.

1. **On the phone:** install **Bugjaeger Mobile ADB** from the Play Store, then download **Relay-Watch-1.1.0.apk** from the Drive link above (it lands in Downloads).
2. **Watch on Wi-Fi:** watch Settings › Connections › Wi-Fi › join the same network as the phone.
3. **Developer options:** watch Settings › About watch › Software information › tap **Software version** 5 times until it says developer mode is on.
4. **Debugging:** watch Settings › **Developer options** › turn on **ADB debugging**, then **Wireless debugging** (tap Allow / "Always allow on this network" if asked).
5. **Pair the phone:** in Wireless debugging tap **Pair new device**. The watch shows a **pairing code** and an **IP address:port**.
   In Bugjaeger tap the **plug icon** (top) › **Pair** › type that IP, port and code › **Pair**.
6. **Connect:** back on the watch's Wireless debugging screen, note the **IP address & port** shown at the top (a different port than the pairing one). In Bugjaeger enter it and tap **Connect**. If the watch asks "Allow debugging?", tap **Allow**.
7. **Install:** in Bugjaeger tap **+** (top) › **Select APK file** › pick **Relay-Watch-1.1.0.apk** › wait for **Success**.
8. **Let it update itself later (one line):** in Bugjaeger open the **Shell** tab and run
   `appops set com.greywolf.relay REQUEST_INSTALL_PACKAGES allow`
   (Galaxy Watch has no "Install unknown apps" switch; this is that switch.)
9. **Turn debugging off** again (Developer options › ADB debugging off) to save battery.
10. **Open Relay on the watch** and allow notifications.
11. **On the phone:** Relay › Settings › **Watch**. If the watch is paired to this phone in Galaxy Wearable it says **Connected · Bluetooth** → tap **Send test**; the watch double-buzzes.

**Watch paired to someone else's phone?** On the watch: Relay › **Pair with PIN**. On your phone: Settings › Watch › **Pair with PIN** › type the 6 digits. Keep the watch's **Wi-Fi link** on.

**Older watch software** (no "Pair new device", only "Debug over Wi-Fi"): turn that on and in Bugjaeger connect straight to the IP it shows (port 5555), then continue at step 7.

**Later updates:** the phone's Watch screen says when a new watch version is out. On the watch: Relay › Updates › Download › Install. If it says it can't install apps, do step 8, or update with Universal Installer (A).

## Approve on watch (Relay 1.2.0 + watch 1.1.0)

In a rule's **Lock screen** action › **Unlock** pick **Approve on watch** (or **Watch and PIN**). When the lock shows, the watch buzzes with **Unlock phone?**: swipe **Approve** all the way right (or tap ✕ to deny). If the watch isn't reachable within 3 seconds the phone shows the PIN pad straight away; in Approve-on-watch mode **Use PIN instead** is always there.
On first use, allow Relay's notifications on the watch; if the prompt only shows as a notification (Android can block a background app from opening a full screen), tap it to answer.
