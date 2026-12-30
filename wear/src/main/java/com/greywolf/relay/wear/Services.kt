package com.greywolf.relay.wear

import android.app.Application
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.greywolf.relay.link.Hello
import com.greywolf.relay.link.LanServer
import com.greywolf.relay.link.LinkError
import com.greywolf.relay.link.LinkJson
import com.greywolf.relay.link.PairStore
import com.greywolf.relay.link.Pairing
import com.greywolf.relay.link.Paths
import com.greywolf.relay.link.Sealer
import com.greywolf.relay.link.WatchPairing
import com.greywolf.relay.link.WifiKeeper
import com.greywolf.uplink.Uplink
import com.greywolf.uplink.UplinkConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.Inet4Address

class WearApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifier.channels(this)
        // referenced in code so resource shrinking can never drop it again (Play services reads it by name)
        android.util.Log.d("Relay", "wear capabilities: " + resources.getStringArray(com.greywolf.relay.wear.R.array.android_wear_capabilities).joinToString())
        ApproveHub.channel(this)
        WatchHub.init(this)
        // The watch app's own update channel. Installing needs "Install unknown apps", which Galaxy Watch has no
        // screen for: the setup steps grant it once with adb (see README).
        Uplink.init(this, UplinkConfig(
            manifestFileId = BuildConfig.UPLINK_MANIFEST_ID,
            signerSha256 = listOf(BuildConfig.UPLINK_SIGNER_SHA256),
            appName = "Relay Watch",
            accentColors = intArrayOf(0xFF8AB0FF.toInt(), 0xFFB9CCFF.toInt(), 0xFF8FE3B6.toInt()),
            notificationIcon = R.drawable.ic_stat_relay,
            relaunchAfterUpdate = false,
        ))
        if (Prefs.wifiLink(this)) LanService.start(this, pairing = false)
    }
}

/** Data Layer messages from Relay on the phone. The system starts this when one arrives, even if the app is closed. */
class RelayWearListener : WearableListenerService() {
    override fun onMessageReceived(e: MessageEvent) {
        WatchHub.init(this)
        when (e.path) {
            Paths.APPROVE_REQ -> runCatching { ApproveHub.receiveFromDataLayer(this, com.greywolf.relay.link.ApprovalJson.req(LinkJson.obj(e.data)), e.sourceNodeId) }
                .onFailure { Log.w("RelayWear", "bad approval request", it) }
            Paths.ONE_USE_ACK -> runCatching { OneUseHub.onAck(com.greywolf.relay.link.OneUseLink.ack(LinkJson.obj(e.data))) }
            Paths.APPROVE_CANCEL -> runCatching { ApproveHub.cancel(this, LinkJson.obj(e.data).optString("id")) }
            Paths.NOTIFY -> runCatching { Notifier.receive(this, LinkJson.note(LinkJson.obj(e.data))) }.onFailure { Log.w("RelayWear", "bad note", it) }
            // the phone asking who's there: answer with this watch's version, then update the status
            Paths.HELLO -> PhoneLink.scope.launch {
                val h = LinkJson.bytes(LinkJson.hello(WatchHub.hello(this@RelayWearListener)))
                runCatching { com.greywolf.relay.link.DataLayer.send(this@RelayWearListener, e.sourceNodeId, Paths.HELLO, h) }
                WatchHub.refresh(this@RelayWearListener)
            }
        }
    }

    override fun onCapabilityChanged(info: CapabilityInfo) {
        PhoneLink.scope.launch {
            WatchHub.refresh(this@RelayWearListener)
            if (info.nodes.isNotEmpty()) PhoneLink.hello(this@RelayWearListener)
        }
    }
}

/**
 * The Wi-Fi link (for when the watch isn't paired to the phone running Relay, e.g. it's paired to a parent's phone):
 * keeps the watch on Wi-Fi, listens on a small socket and announces itself with NSD. Also runs the PIN pairing.
 * A foreground service, because Wear OS stops background work quickly; it costs battery, which the app says.
 */
class LanService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var server: LanServer
    private lateinit var wifi: WifiKeeper
    private var pairing: WatchPairing? = null
    private var pinJob: Job? = null
    private var sealer: Sealer? = null
    private val store by lazy { PairStore(this) }

    override fun onBind(intent: Intent?): IBinder? = null

    private var downJob: Job? = null
    private var charging = false
    private val power = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> setCharging(true)
                Intent.ACTION_POWER_DISCONNECTED -> setCharging(false)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        WatchHub.init(this)
        goForeground()
        server = LanServer(this) { req, _ -> handle(req) }
        wifi = WifiKeeper(this)
        // crash-loop guard: if this service keeps getting restarted, turn the Wi-Fi link off instead of fighting the system
        if (Prefs.noteStart(this)) {
            Log.w("RelayWear", "Wi-Fi link restarted too often; turning it off")
            Prefs.setWifiLink(this, false)
            WatchHub.updateStatus { it.copy(wifiLinkOn = false, wifiUp = false) }
            Notifier.serviceNote(this, "Relay turned its Wi-Fi link off", "It kept restarting. Switch it back on in Relay if you need it.")
            stopSelf(); return
        }
        registerReceiver(power, IntentFilter().apply { addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED) })
        charging = isCharging()
        if (charging) WatchHub.updateStatus { it.copy(wifiPausedCharging = true, wifiUp = false) } else holdWifi()
    }

    private fun isCharging(): Boolean {
        val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
        return b.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0
    }

    /** On the charger the Wi-Fi link lets go of Wi-Fi and stops announcing (pairing still works if you open it). */
    private fun setCharging(on: Boolean) {
        if (on == charging) return
        charging = on
        WatchHub.updateStatus { it.copy(wifiPausedCharging = on && pairing == null) }
        if (on && pairing == null) { downJob?.cancel(); wifi.release(); server.stop(); WatchHub.updateStatus { it.copy(wifiUp = false) } }
        else if (!on) holdWifi()
    }

    private fun holdWifi() {
        wifi.hold { up ->
            WatchHub.updateStatus { it.copy(wifiUp = up) }
            if (up) {
                // Wi-Fi often blips when Bluetooth reconnects: don't tear the server down and re-announce for that
                downJob?.cancel(); downJob = null
                if (!server.running) scope.launch { startServer() }
            } else {
                downJob?.cancel()
                downJob = scope.launch { delay(20_000); if (wifi.network == null) server.stop() }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAIR -> beginPairing()
            ACTION_STOP_PAIR -> endPairing()
        }
        if (intent?.action != ACTION_PAIR && pairing == null && !Prefs.wifiLink(this)) stopSelf()
        return START_STICKY
    }

    private fun goForeground() {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = NotificationCompat.Builder(this, Notifier.SERVICE).setSmallIcon(R.drawable.ic_stat_relay)
            .setContentTitle("Relay Wi-Fi link").setContentText("Listening for your phone on Wi-Fi").setOngoing(true).setSilent(true)
            .setContentIntent(open).setPriority(NotificationCompat.PRIORITY_MIN).setCategory(NotificationCompat.CATEGORY_SERVICE).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        else if (Build.VERSION.SDK_INT >= 29) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        else startForeground(7, n)
    }

    private fun serviceName() = "Relay watch ${store.get()?.pairId ?: (Build.MODEL ?: "").take(12)}"

    private fun attrs() = mapOf(
        "role" to Hello.WATCH, "pair" to (store.get()?.pairId ?: ""), "pairing" to if (pairing != null) "1" else "0",
        "name" to (Build.MODEL ?: "Watch").take(30), "vc" to BuildConfig.VERSION_CODE.toString(),
    )

    private fun startServer() {
        try {
            server.start(serviceName(), attrs())
            publishPin()
        } catch (e: Exception) {
            Log.w("RelayWear", "server", e)
            if (pairing != null) WatchHub.setPair(PairUi.Failed("Couldn't open the Wi-Fi link: ${e.message}"))
        }
    }

    private fun address(): String {
        val cm = getSystemService(ConnectivityManager::class.java)
        val lp: LinkProperties? = wifi.network?.let { cm.getLinkProperties(it) }
        val ip = lp?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address }?.hostAddress ?: return ""
        return if (server.port > 0) "$ip:${server.port}" else ip
    }

    // ---------------- pairing ----------------

    private fun beginPairing() {
        pairing = WatchPairing(Pairing.newPin(), (Build.MODEL ?: "Watch").take(30))
        if (charging) { WatchHub.updateStatus { it.copy(wifiPausedCharging = false) }; holdWifi() }
        if (wifi.network == null || !server.running) WatchHub.setPair(PairUi.WaitingForWifi)
        else { server.announce(serviceName(), attrs()); publishPin() }
        pinJob?.cancel()
        pinJob = scope.launch {
            while (isActive) {
                delay(1_000)
                val p = pairing ?: break
                if (p.expired(System.currentTimeMillis()) || p.locked) {
                    pairing = WatchPairing(Pairing.newPin(), (Build.MODEL ?: "Watch").take(30))
                    publishPin()
                }
            }
        }
    }

    private fun publishPin() {
        val p = pairing ?: return
        if (!server.running) return
        WatchHub.setPair(PairUi.ShowPin(p.pin, p.createdAt + WatchPairing.LIFETIME_MS, address(), p.failures))
    }

    private fun endPairing() {
        pinJob?.cancel(); pairing = null
        if (charging) { wifi.release(); server.stop(); WatchHub.updateStatus { it.copy(wifiPausedCharging = true, wifiUp = false) } }
        if (WatchHub.pair.value !is PairUi.Paired) WatchHub.setPair(PairUi.Off)
        if (server.running) server.announce(serviceName(), attrs())
        if (!Prefs.wifiLink(this)) stopSelf()
    }

    // ---------------- requests from the phone ----------------

    private suspend fun handle(req: JSONObject): JSONObject = when (req.optString("t")) {
        "pair1" -> {
            val p = pairing ?: throw LinkError(LinkError.NOT_PAIRED, "Open Pair on the watch first")
            p.onPair1(req)
        }
        "pair3" -> {
            val p = pairing ?: throw LinkError(LinkError.NOT_PAIRED, "pairing closed on the watch")
            try {
                val (rec, reply) = p.onPair3(req)
                store.save(rec)
                store.lastSeen = System.currentTimeMillis()
                sealer = null
                Prefs.setWifiLink(this, true)
                pairing = null; pinJob?.cancel()
                WatchHub.setPair(PairUi.Paired(rec.peerName))
                WatchHub.updateStatus { it.copy(wifiPairedWith = rec.peerName, wifiLinkOn = true) }
                server.announce(serviceName(), attrs())
                reply
            } catch (e: LinkError) {
                publishPin()
                throw e
            }
        }
        "sealed" -> {
            val rec = store.get() ?: throw LinkError(LinkError.NOT_PAIRED, "this watch isn't paired over Wi-Fi")
            val s = sealer ?: Sealer(rec, Hello.WATCH).also { sealer = it }
            val m = s.open(req)
            store.lastSeen = System.currentTimeMillis()
            WatchHub.refresh(this)
            when (m.type) {
                "notify" -> {
                    val n = LinkJson.note(m.body)
                    Notifier.receive(this, n)
                    s.seal("ack", JSONObject().put("id", n.id))
                }
                "hello" -> s.seal("hello", LinkJson.hello(WatchHub.hello(this)))
                "approve_req" -> {
                    val shown = ApproveHub.receive(this, com.greywolf.relay.link.ApprovalJson.req(m.body), ApproveHub.Origin(com.greywolf.relay.link.Via.WIFI))
                    if (shown != null) s.seal("approve_reply", com.greywolf.relay.link.ApprovalJson.reply(shown)) else s.seal("ack", JSONObject())
                }
                "approve_cancel" -> { ApproveHub.cancel(this, m.body.optString("id")); s.seal("ack", JSONObject()) }
                "unpair" -> {
                    store.clear(); sealer = null
                    WatchHub.updateStatus { it.copy(wifiPairedWith = "") }
                    s.seal("ack", JSONObject())
                }
                else -> throw LinkError(LinkError.BAD_FRAME, "unknown message ${m.type}")
            }
        }
        "ping" -> JSONObject().put("t", "pong").put("role", Hello.WATCH)
        else -> throw LinkError(LinkError.BAD_FRAME, "unknown request")
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(power) }
        downJob?.cancel()
        wifi.release()
        server.destroy()
        scope.cancel()
        WatchHub.updateStatus { it.copy(wifiUp = false) }
        super.onDestroy()
    }

    companion object {
        const val ACTION_PAIR = "pair"
        const val ACTION_STOP_PAIR = "stop_pair"

        fun start(ctx: Context, pairing: Boolean) {
            val i = Intent(ctx, LanService::class.java).setAction(if (pairing) ACTION_PAIR else "run")
            runCatching { ctx.startForegroundService(i) }.onFailure { Log.w("RelayWear", "start", it) }
        }

        fun stopPairing(ctx: Context) {
            runCatching { ctx.startService(Intent(ctx, LanService::class.java).setAction(ACTION_STOP_PAIR)) }
        }

        fun stop(ctx: Context) = ctx.stopService(Intent(ctx, LanService::class.java))
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        if (Prefs.wifiLink(ctx)) LanService.start(ctx, pairing = false)
    }
}
