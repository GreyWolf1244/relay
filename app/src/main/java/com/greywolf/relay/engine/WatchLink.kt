package com.greywolf.relay.engine

import android.content.Context
import android.os.Build
import android.util.Log
import com.google.android.gms.wearable.CapabilityInfo
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.greywolf.relay.BuildConfig
import com.greywolf.relay.core.LogEntry
import com.greywolf.relay.core.Outcome
import com.greywolf.relay.data.Store
import com.greywolf.relay.link.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** What the phone knows about the watch (Settings › Watch). */
data class WatchState(
    /** Watches running Relay that the Data Layer can reach now (nearby = Bluetooth). */
    val dlWatches: List<DataLayer.Node> = emptyList(),
    /** Wear OS watches connected to this phone that don't have Relay (yet). */
    val otherWatches: List<DataLayer.Node> = emptyList(),
    /** Wi-Fi pairing (PIN): the watch's name, or "". */
    val wifiPairedWith: String = "",
    /** The Wi-Fi link answered recently. */
    val wifiReachable: Boolean = false,
    val wifiLastSeen: Long = 0,
    val queued: Int = 0,
    val watchVersionName: String = "",
    val watchVersionCode: Long = 0,
    val latestWatchName: String = "",
    val latestWatchCode: Long = 0,
    /** Drive file id of the newest watch APK (for "update with Universal Installer"). */
    val latestWatchApkId: String = "",
    val lastResult: String = "",
    val checking: Boolean = false,
    val checkedAt: Long = 0,
) {
    val via: Via get() = dlWatches.firstOrNull()?.via ?: if (wifiReachable) Via.WIFI else Via.NONE
    val watchName: String get() = dlWatches.firstOrNull()?.name ?: wifiPairedWith
    val watchOutOfDate get() = latestWatchCode > 0 && watchVersionCode in 1 until latestWatchCode
    val anyWatch get() = dlWatches.isNotEmpty() || wifiPairedWith.isNotBlank()
}

/** The result of one "Notify watch". */
sealed interface Delivery {
    data class Delivered(val via: Via) : Delivery
    data class Queued(val reason: String) : Delivery
    data class Failed(val reason: String) : Delivery
}

/**
 * The phone's side of the watch link. Sends with the Wearable Data Layer first (Bluetooth, or Wi-Fi/cloud through
 * Google, whichever the watch has), then the PIN-paired Wi-Fi link, and otherwise queues the notification and
 * retries (backing off, for up to 6 hours, and right away when the watch says hello). Every outcome is logged.
 */
object WatchLink {
    private const val TAG = "RelayWatch"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queueLock = Mutex()
    private var flushJob: Job? = null
    private var server: LanServer? = null
    private var sealer: Sealer? = null

    private val _state = MutableStateFlow(WatchState())
    val state: StateFlow<WatchState> = _state.asStateFlow()

    private data class Queued(val note: WatchNote, val ruleId: String, val firstAt: Long, val attempts: Int, val nextAt: Long)

    private fun pairs(ctx: Context) = PairStore(ctx.applicationContext)
    private fun lan(ctx: Context) = LanPeerLink(ctx.applicationContext, pairs(ctx), Hello.PHONE)
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("relay_watch", Context.MODE_PRIVATE)

    /** Called when the engine starts: Wi-Fi server (if paired), the queue's retry timer, a first look. */
    fun start(ctx: Context) {
        val app = ctx.applicationContext
        val p = prefs(app)
        _state.value = _state.value.copy(
            wifiPairedWith = pairs(app).get()?.peerName ?: "", wifiLastSeen = pairs(app).lastSeen,
            watchVersionName = p.getString("watch_vn", "") ?: "", watchVersionCode = p.getLong("watch_vc", 0),
            latestWatchName = p.getString("latest_vn", "") ?: "", latestWatchCode = p.getLong("latest_vc", 0),
            latestWatchApkId = p.getString("latest_apk", "") ?: "",
            queued = readQueue(app).size,
        )
        startServer(app)
        scheduleFlush(app)
    }

    // ---------------- sending ----------------

    suspend fun deliver(ctx: Context, note: WatchNote, ruleId: String): Delivery {
        val app = ctx.applicationContext
        val r = trySend(app, note)
        if (r is Delivery.Delivered) { _state.value = _state.value.copy(lastResult = "Delivered via ${r.via.label}"); return r }
        val hasWatch = DataLayer.connected(app).isNotEmpty() || pairs(app).get() != null
        if (!hasWatch) return Delivery.Failed("no watch: install Relay on the watch, or pair it in Settings › Watch")
        enqueue(app, note, ruleId)
        return Delivery.Queued((r as? Delivery.Failed)?.reason ?: "watch not reachable")
    }

    private suspend fun trySend(app: Context, note: WatchNote): Delivery {
        var why = "watch not reachable"
        for (node in DataLayer.withCapability(app, Paths.CAP_WATCH)) {
            try {
                DataLayer.send(app, node.id, Paths.NOTIFY, LinkJson.bytes(LinkJson.note(note)))
                return Delivery.Delivered(node.via)
            } catch (e: Exception) { why = "Data Layer: ${e.message ?: "send failed"}" }
        }
        val lan = lan(app)
        if (lan.paired) {
            try {
                lan.send("notify", LinkJson.note(note))
                markWifi(app, true)
                return Delivery.Delivered(Via.WIFI)
            } catch (e: Exception) {
                markWifi(app, false)
                why = "Wi-Fi: ${e.message ?: "no answer"}"
            }
        }
        return Delivery.Failed(why)
    }

    private fun markWifi(app: Context, ok: Boolean) {
        _state.value = _state.value.copy(wifiReachable = ok, wifiLastSeen = if (ok) System.currentTimeMillis() else _state.value.wifiLastSeen)
    }

    // ---------------- queue + retries ----------------

    private fun qFile(ctx: Context) = File(ctx.filesDir, "watch_queue.json")

    private fun readQueue(ctx: Context): List<Queued> = runCatching {
        val f = qFile(ctx); if (!f.exists()) return emptyList()
        val a = JSONArray(f.readText())
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Queued(LinkJson.note(o.getJSONObject("note")), o.optString("rule"), o.optLong("first"), o.optInt("tries"), o.optLong("next"))
        }
    }.getOrDefault(emptyList())

    private fun writeQueue(ctx: Context, l: List<Queued>) {
        val a = JSONArray().apply {
            l.forEach { put(JSONObject().put("note", LinkJson.note(it.note)).put("rule", it.ruleId).put("first", it.firstAt).put("tries", it.attempts).put("next", it.nextAt)) }
        }
        val tmp = File(ctx.filesDir, "watch_queue.json.tmp"); tmp.writeText(a.toString()); tmp.renameTo(qFile(ctx))
        _state.value = _state.value.copy(queued = l.size)
    }

    private suspend fun enqueue(app: Context, note: WatchNote, ruleId: String) = queueLock.withLock {
        val now = System.currentTimeMillis()
        writeQueue(app, (readQueue(app) + Queued(note, ruleId, now, 1, now + Retry.delayAfter(1))).takeLast(50))
        scheduleFlush(app)
    }

    /** Try everything waiting now (the watch said hello, came back in range, or "Retry now"). */
    fun flushNow(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch { flush(app, force = true); scheduleFlush(app) }
    }

    fun clearQueue(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch { queueLock.withLock { writeQueue(app, emptyList()) } }
    }

    private fun scheduleFlush(app: Context) {
        flushJob?.cancel()
        flushJob = scope.launch {
            while (true) {
                val q = readQueue(app)
                if (q.isEmpty()) break
                val wait = (q.minOf { it.nextAt } - System.currentTimeMillis()).coerceAtLeast(1_000)
                delay(wait)
                flush(app, force = false)
            }
        }
    }

    private suspend fun flush(app: Context, force: Boolean) = queueLock.withLock {
        val now = System.currentTimeMillis()
        val keep = mutableListOf<Queued>()
        val store = Store.get(app)
        for (q in readQueue(app)) {
            if (!force && q.nextAt > now) { keep += q; continue }
            when (val r = trySend(app, q.note)) {
                is Delivery.Delivered -> store.addLog(LogEntry(q.ruleId, q.note.ruleName.ifBlank { "Watch" }, now, Outcome.RAN, "queued watch notification",
                    listOf("✓ notify watch “${q.note.title}”  (delivered via ${r.via.label} after ${q.attempts + 1} tries)")))
                else -> if (Retry.expired(q.firstAt, now)) {
                    store.addLog(LogEntry(q.ruleId, q.note.ruleName.ifBlank { "Watch" }, now, Outcome.FAILED, "queued watch notification",
                        listOf("✗ notify watch “${q.note.title}”: gave up after 6 h (${(r as? Delivery.Failed)?.reason ?: "not reachable"})")))
                } else keep += q.copy(attempts = q.attempts + 1, nextAt = now + Retry.delayAfter(q.attempts + 1))
            }
        }
        writeQueue(app, keep)
    }

    // ---------------- status ----------------

    suspend fun refresh(ctx: Context) {
        val app = ctx.applicationContext
        _state.value = _state.value.copy(checking = true)
        val withRelay = DataLayer.withCapability(app, Paths.CAP_WATCH)
        val others = DataLayer.connected(app).filter { n -> withRelay.none { it.id == n.id } }
        val hello = LinkJson.bytes(LinkJson.hello(phoneHello(app)))
        withRelay.forEach { runCatching { DataLayer.send(app, it.id, Paths.HELLO, hello) } }
        var reachable = false
        val lan = lan(app)
        if (lan.paired) {
            reachable = try {
                val r = lan.send("hello", LinkJson.hello(phoneHello(app)), searchMs = 5_000)
                onWatchHello(app, LinkJson.hello(r.body)); true
            } catch (e: Exception) { false }
        }
        _state.value = _state.value.copy(
            dlWatches = withRelay, otherWatches = others, wifiPairedWith = pairs(app).get()?.peerName ?: "",
            wifiReachable = reachable, wifiLastSeen = pairs(app).lastSeen, checking = false, checkedAt = System.currentTimeMillis(),
            queued = readQueue(app).size,
        )
        checkLatestWatch(app)
    }

    fun phoneHello(ctx: Context) = Hello(Hello.PHONE, Build.MODEL ?: "Phone", BuildConfig.VERSION_CODE.toLong(), BuildConfig.VERSION_NAME, pairs(ctx).get()?.pairId ?: "")

    fun onWatchHello(ctx: Context, h: Hello) {
        if (h.role != Hello.WATCH) return
        prefs(ctx).edit().putString("watch_vn", h.versionName).putLong("watch_vc", h.versionCode).apply()
        _state.value = _state.value.copy(watchVersionName = h.versionName, watchVersionCode = h.versionCode)
    }

    /** Reads the watch app's Uplink manifest (public) to tell when the watch app is out of date. */
    private suspend fun checkLatestWatch(app: Context) = withContext(Dispatchers.IO) {
        try {
            val c = URL("https://drive.google.com/uc?export=download&id=${BuildConfig.WATCH_UPLINK_MANIFEST_ID}").openConnection() as HttpURLConnection
            c.connectTimeout = 10_000; c.readTimeout = 10_000; c.instanceFollowRedirects = true
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val vc = o.optLong("versionCode"); val vn = o.optString("versionName"); val apk = o.optString("apkFileId")
            if (vc > 0) {
                prefs(app).edit().putLong("latest_vc", vc).putString("latest_vn", vn).putString("latest_apk", apk).apply()
                _state.value = _state.value.copy(latestWatchCode = vc, latestWatchName = vn, latestWatchApkId = apk)
            }
        } catch (e: Exception) { Log.d(TAG, "watch manifest: ${e.message}") }
    }

    // ---------------- Wi-Fi pairing ----------------

    /** Watches on this Wi-Fi showing a pairing PIN. */
    suspend fun findPairingWatches(ctx: Context, timeoutMs: Long = 12_000): List<LanPeer> =
        LanClient.discover(ctx.applicationContext, timeoutMs, { it.role == Hello.WATCH && it.pairing }, stopAtFirst = false)

    suspend fun pair(ctx: Context, peer: LanPeer, pin: String): PairRecord {
        val app = ctx.applicationContext
        val rec = LanClient.pair(peer, PhonePairing(Build.MODEL ?: "Phone"), pin)
        pairs(app).save(rec)
        pairs(app).lastAddress = peer.host to peer.port
        pairs(app).lastSeen = System.currentTimeMillis()
        sealer = null
        _state.value = _state.value.copy(wifiPairedWith = rec.peerName, wifiReachable = true, wifiLastSeen = System.currentTimeMillis())
        startServer(app)
        flushNow(app)
        return rec
    }

    fun unpair(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch {
            runCatching { lan(app).send("unpair", JSONObject(), searchMs = 3_000) }
            pairs(app).clear()
            sealer = null
            stopServer()
            _state.value = _state.value.copy(wifiPairedWith = "", wifiReachable = false)
        }
    }

    /** The phone listens too (only when paired), so a watch button can run a rule over Wi-Fi. */
    private fun startServer(app: Context) {
        val rec = pairs(app).get() ?: return
        try {
            val s = server ?: LanServer(app) { req, _ -> handle(app, req) }.also { server = it }
            s.start("Relay phone ${rec.pairId}", mapOf("role" to Hello.PHONE, "pair" to rec.pairId, "name" to (Build.MODEL ?: "Phone").take(30)))
        } catch (e: Exception) { Log.w(TAG, "server", e) }
    }

    private fun stopServer() { server?.stop() }

    private suspend fun handle(app: Context, req: JSONObject): JSONObject {
        if (req.optString("t") == "ping") return JSONObject().put("t", "pong").put("role", Hello.PHONE)
        val rec = pairs(app).get() ?: throw LinkError(LinkError.NOT_PAIRED, "this phone isn't paired over Wi-Fi")
        val s = sealer ?: Sealer(rec, Hello.PHONE).also { sealer = it }
        val m = s.open(req)
        pairs(app).lastSeen = System.currentTimeMillis()
        markWifi(app, true)
        return when (m.type) {
            "run_rule" -> { runRule(app, LinkJson.run(m.body)); s.seal("ack", JSONObject()) }
            "approve_reply" -> { WatchApproval.onReply(ApprovalJson.reply(m.body)); s.seal("ack", JSONObject()) }
            "one_use" -> s.seal("one_use_ack", OneUseLink.ack(onOneUse(app, OneUseLink.grant(m.body), "Wi-Fi")))
            "hello" -> { onWatchHello(app, LinkJson.hello(m.body)); flushNow(app); s.seal("hello", LinkJson.hello(phoneHello(app))) }
            else -> throw LinkError(LinkError.BAD_FRAME, "unknown message ${m.type}")
        }
    }

    /**
     * A one-use PIN made on the watch: check it (fresh, not seen before, sane PIN and expiry), keep only its hash,
     * log it, and answer so the watch shows the PIN only once it's saved.
     */
    @Synchronized fun onOneUse(ctx: Context, g: OneUseGrant, via: String): OneUseAck {
        val app = ctx.applicationContext
        val now = System.currentTimeMillis()
        val p = prefs(app)
        val seen = (p.getString("one_use_seen", "") ?: "").split(',').filter { it.isNotBlank() }
        val phone = Build.MODEL ?: "Phone"
        OneUseLink.problem(g, now) { it in seen }?.let { why ->
            // the same grant again (the watch retried over the other link): still fine if it's saved and unused
            if (why == "already used") return Store.get(app).oneUse.value.firstOrNull { it.id == g.id && it.live(now) }
                ?.let { OneUseAck(g.id, true, it.expiresAt, phone = phone) } ?: OneUseAck(g.id, false, why = why, phone = phone)
            Store.get(app).addLog(LogEntry("", "One-use PIN", now, Outcome.FAILED, "watch ($via)", listOf("✗ Refused a one-use PIN from the watch: $why")))
            return OneUseAck(g.id, false, why = why, phone = phone)
        }
        p.edit().putString("one_use_seen", (seen + g.id).takeLast(60).joinToString(",")).commit()
        val pin = com.greywolf.relay.core.OneUse.make(g.pin, g.label, com.greywolf.relay.core.OneUsePin.WATCH, now, g.ttlMs, id = g.id)
        Store.get(app).addOneUse(pin)
        val until = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(pin.expiresAt))
        Store.get(app).addLog(LogEntry("", "One-use PIN", now, Outcome.RAN, "watch ($via)", listOf("✓ Your watch made a one-use PIN (works once, until $until)")))
        return OneUseAck(g.id, true, pin.expiresAt, phone = phone)
    }

    fun runRule(ctx: Context, r: RunRule) {
        val app = ctx.applicationContext
        if (Store.get(app).rule(r.ruleId) == null) return
        RelayEngine.manual(app, r.ruleId, "${r.source} (watch)")
    }

    /** Settings › Watch › Send test. */
    suspend fun sendTest(ctx: Context): Delivery = deliver(ctx, WatchNote("test-${System.currentTimeMillis()}", "Relay test",
        "If this buzzed, your watch is linked.", Vibe.DOUBLE, "bell", "blue", listOf(NoteButton(NoteButton.DISMISS, "Dismiss")),
        System.currentTimeMillis(), "Test"), "")
}

/** Data Layer messages from Relay on the watch: a "Run rule" button, or hello (its version; flush the queue). */
class PhoneWearListener : WearableListenerService() {
    override fun onMessageReceived(e: MessageEvent) {
        when (e.path) {
            Paths.RUN_RULE -> runCatching { WatchLink.runRule(this, LinkJson.run(LinkJson.obj(e.data))) }
            Paths.APPROVE_REPLY -> runCatching { WatchApproval.onReply(ApprovalJson.reply(LinkJson.obj(e.data))) }
            Paths.ONE_USE -> runCatching {
                val ack = WatchLink.onOneUse(this, OneUseLink.grant(LinkJson.obj(e.data)), "Bluetooth / cloud")
                val src = e.sourceNodeId
                kotlinx.coroutines.runBlocking { runCatching { DataLayer.send(this@PhoneWearListener, src, Paths.ONE_USE_ACK, LinkJson.bytes(OneUseLink.ack(ack))) } }
            }
            Paths.HELLO -> runCatching {
                WatchLink.onWatchHello(this, LinkJson.hello(LinkJson.obj(e.data)))
                WatchLink.flushNow(this)
            }
        }
    }

    override fun onCapabilityChanged(info: CapabilityInfo) {
        if (info.nodes.isNotEmpty()) WatchLink.flushNow(this)
    }
}
