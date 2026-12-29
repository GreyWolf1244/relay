# Put Relay on your Galaxy Watch4 (no computer)

Wear OS can't install an APK by tapping it, so the phone installs it over Wi-Fi with **Bugjaeger** (free on the Play Store, has ads). One time only; after that the watch updates itself from Relay › Updates.

**You need:** the phone that has Relay 1.1.0, the watch, and both on the **same Wi-Fi**.

1. **On the phone:** install **Bugjaeger Mobile ADB** from the Play Store, then download **Relay-Watch-1.0.0.apk** from the Drive link (it lands in Downloads).
2. **Watch on Wi-Fi:** watch Settings › Connections › Wi-Fi › join the same network as the phone.
3. **Developer options:** watch Settings › About watch › Software information › tap **Software version** 5 times until it says developer mode is on.
4. **Debugging:** watch Settings › **Developer options** › turn on **ADB debugging**, then **Wireless debugging** (tap Allow / "Always allow on this network" if asked).
5. **Pair the phone:** in Wireless debugging tap **Pair new device**. The watch shows a **pairing code** and an **IP address:port**.
   In Bugjaeger tap the **plug icon** (top) › **Pair** › type that IP, port and code › **Pair**.
6. **Connect:** back on the watch's Wireless debugging screen, note the **IP address & port** shown at the top (a different port than the pairing one). In Bugjaeger enter it and tap **Connect**. If the watch asks "Allow debugging?", tap **Allow**.
7. **Install:** in Bugjaeger tap **+** (top) › **Select APK file** › pick **Relay-Watch-1.0.0.apk** › wait for **Success**.
8. **Let it update itself later (one line):** in Bugjaeger open the **Shell** tab and run
   `appops set com.greywolf.relay REQUEST_INSTALL_PACKAGES allow`
   (Galaxy Watch has no "Install unknown apps" switch; this is that switch.)
9. **Turn debugging off** again (Developer options › ADB debugging off) to save battery.
10. **Open Relay on the watch** and allow notifications.
11. **On the phone:** Relay › Settings › **Watch**. If the watch is paired to this phone in Galaxy Wearable it says **Connected · Bluetooth** → tap **Send test**; the watch double-buzzes.

**Watch paired to someone else's phone?** On the watch: Relay › **Pair with PIN**. On your phone: Settings › Watch › **Pair with PIN** › type the 6 digits. Keep the watch's **Wi-Fi link** on.

**Older watch software** (no "Pair new device", only "Debug over Wi-Fi"): turn that on and in Bugjaeger connect straight to the IP it shows (port 5555), then continue at step 7.

**Later updates:** the phone's Watch screen says when a new watch version is out. On the watch: Relay › Updates › Download › Install. If it says it can't install apps, do step 8 (or repeat steps 4–7 with the new APK).
