package com.greywolf.relay.link

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.coroutines.resume

private const val TAG = "RelayLan"

/** A Relay device seen on the local network. */
data class LanPeer(val serviceName: String, val host: String, val port: Int, val attrs: Map<String, String>) {
    val role get() = attrs["role"] ?: ""
    val pairId get() = attrs["pair"] ?: ""
    val name get() = attrs["name"] ?: serviceName
    val pairing get() = attrs["pairing"] == "1"
}

/**
 * The Wi-Fi link's listening side: a socket server on a random port, announced on the network with NSD (mDNS) so
 * the other app can find it without typing an address. Each connection is one request frame and one reply frame.
 */
class LanServer(
    private val ctx: Context,
    private val handler: suspend (JSONObject, String) -> JSONObject,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var server: ServerSocket? = null
    private var reg: NsdManager.RegistrationListener? = null
    private val nsd get() = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
    val port get() = server?.localPort ?: 0
    val running get() = server?.isClosed == false

    fun start(serviceName: String, attrs: Map<String, String>) {
        if (running) { announce(serviceName, attrs); return }
        val s = ServerSocket(0)
        server = s
        scope.launch {
            while (isActive && !s.isClosed) {
                val c = try { s.accept() } catch (e: Exception) { break }
                launch { serve(c) }
            }
        }
        announce(serviceName, attrs)
    }

    /** (Re)announce with new attributes, e.g. when pairing mode turns on or off. */
    fun announce(serviceName: String, attrs: Map<String, String>) {
        // re-registering with mDNS over and over (Wi-Fi dropping in and out) can wedge the system's NSD service on
        // some watches: only re-announce when something actually changed, and never more than once every 5 s
        val key = "$serviceName|$port|" + attrs.toSortedMap().toString()
        val now = System.currentTimeMillis()
        if (reg != null && key == lastKey) return
        if (reg != null && now - lastAt < 5_000) { pending = serviceName to attrs; scheduleRetry(); return }
        lastKey = key; lastAt = now; pending = null
        unregister()
        val info = NsdServiceInfo().apply {
            this.serviceName = serviceName
            serviceType = Paths.NSD_TYPE
            port = this@LanServer.port
            attrs.forEach { (k, v) -> setAttribute(k, v) }
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) { Log.d(TAG, "announced ${i.serviceName}") }
            override fun onRegistrationFailed(i: NsdServiceInfo, code: Int) { Log.w(TAG, "announce failed $code") }
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, code: Int) {}
        }
        reg = l
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { Log.w(TAG, "register", it) }
    }

    @Volatile private var lastKey = ""
    @Volatile private var lastAt = 0L
    @Volatile private var pending: Pair<String, Map<String, String>>? = null
    private var retry: kotlinx.coroutines.Job? = null

    private fun scheduleRetry() {
        if (retry?.isActive == true) return
        retry = scope.launch { kotlinx.coroutines.delay(5_000); pending?.let { (n, a) -> if (running) announce(n, a) } }
    }

    private fun unregister() {
        reg?.let { runCatching { nsd.unregisterService(it) } }
        reg = null
    }

    private suspend fun serve(c: Socket) = withContext(Dispatchers.IO) {
        c.use {
            try {
                it.soTimeout = 20_000
                val req = Frames.read(it.getInputStream())
                val reply = try { handler(req, it.inetAddress?.hostAddress ?: "") } catch (e: LinkError) {
                    JSONObject().put("t", "error").put("code", e.code).put("error", e.message)
                }
                Frames.write(it.getOutputStream(), reply)
                // a pairing keeps the same connection for its second round
                if (reply.optString("t") == "pair2") {
                    val next = Frames.read(it.getInputStream())
                    val r2 = try { handler(next, it.inetAddress?.hostAddress ?: "") } catch (e: LinkError) {
                        JSONObject().put("t", "pair4").put("ok", false).put("code", e.code).put("error", e.message)
                    }
                    Frames.write(it.getOutputStream(), r2)
                }
            } catch (e: Exception) {
                Log.d(TAG, "connection: ${e.message}")
            }
        }
    }

    fun stop() {
        retry?.cancel(); pending = null; lastKey = ""
        unregister()
        runCatching { server?.close() }
        server = null
    }

    fun destroy() { stop(); scope.cancel() }
}

/** Finds Relay devices on the network (NSD) and talks to them. */
object LanClient {
    /** When set (the watch holding Wi-Fi up), outgoing sockets go over this network instead of the default one. */
    @Volatile var network: Network? = null

    private fun socket(): Socket = Socket().also { s -> network?.let { n -> runCatching { n.bindSocket(s) } } }
    /** Look for Relay services for up to [timeoutMs]; resolves each one found (NSD resolves one at a time). */
    suspend fun discover(ctx: Context, timeoutMs: Long, want: (LanPeer) -> Boolean = { true }, stopAtFirst: Boolean = false): List<LanPeer> {
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
        val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifi.createMulticastLock("relay-nsd").apply { setReferenceCounted(false) }
        runCatching { lock.acquire() }
        val found = java.util.concurrent.ConcurrentLinkedQueue<NsdServiceInfo>()
        val out = mutableListOf<LanPeer>()
        val seen = HashSet<String>()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(i: NsdServiceInfo) { found.add(i) }
            override fun onServiceLost(i: NsdServiceInfo) {}
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, code: Int) { Log.w(TAG, "discovery failed $code") }
            override fun onStopDiscoveryFailed(t: String, code: Int) {}
        }
        try {
            nsd.discoverServices(Paths.NSD_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
            withTimeoutOrNull(timeoutMs) {
                while (true) {
                    val i = found.poll()
                    if (i == null) { delay(150); continue }
                    if (!seen.add(i.serviceName)) continue
                    val r = resolve(nsd, i) ?: continue
                    if (want(r)) { out += r; if (stopAtFirst) break }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "discover", e)
        } finally {
            runCatching { nsd.stopServiceDiscovery(listener) }
            runCatching { lock.release() }
        }
        return out
    }

    @Suppress("DEPRECATION")
    private suspend fun resolve(nsd: NsdManager, i: NsdServiceInfo): LanPeer? = withTimeoutOrNull(5_000) {
        suspendCancellableCoroutine { cont ->
            try {
                nsd.resolveService(i, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(s: NsdServiceInfo, code: Int) { if (cont.isActive) cont.resume(null) }
                    override fun onServiceResolved(s: NsdServiceInfo) {
                        val host = (if (Build.VERSION.SDK_INT >= 34) s.hostAddresses.firstOrNull() else s.host)?.hostAddress
                        val attrs = s.attributes.mapValues { (_, v) -> v?.toString(Charsets.UTF_8) ?: "" }
                        if (cont.isActive) cont.resume(if (host == null) null else LanPeer(s.serviceName, host, s.port, attrs))
                    }
                })
            } catch (e: Exception) { if (cont.isActive) cont.resume(null) }
        }
    }

    /** One request, one reply. */
    suspend fun request(host: String, port: Int, frame: JSONObject, timeoutMs: Int = 6_000): JSONObject = withContext(Dispatchers.IO) {
        socket().use { s ->
            s.connect(InetSocketAddress(host, port), timeoutMs)
            s.soTimeout = timeoutMs * 3
            Frames.write(s.getOutputStream(), frame)
            Frames.read(s.getInputStream())
        }
    }

    /** The pairing conversation (two rounds on one connection). */
    suspend fun pair(peer: LanPeer, p: PhonePairing, pin: String): PairRecord = withContext(Dispatchers.IO) {
        socket().use { s ->
            s.connect(InetSocketAddress(peer.host, peer.port), 6_000)
            s.soTimeout = 20_000
            Frames.write(s.getOutputStream(), p.pair1())
            val r2 = Frames.read(s.getInputStream())
            if (r2.optString("t") == "error") throw LinkError(r2.optString("code"), r2.optString("error"))
            val pair3 = p.onPair2(r2, pin)
            Frames.write(s.getOutputStream(), pair3)
            p.onPair4(Frames.read(s.getInputStream()))
        }
    }
}

/**
 * Keeps the watch on Wi-Fi while the Wi-Fi link is on. Wear OS switches Wi-Fi off when Bluetooth to the phone is up
 * unless an app asks for a Wi-Fi network; this asks (and costs battery, which the watch app says).
 */
class WifiKeeper(ctx: Context) {
    private val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private var cb: ConnectivityManager.NetworkCallback? = null
    @Volatile var network: Network? = null; private set

    fun hold(onChange: (Boolean) -> Unit = {}) {
        if (cb != null) return
        val c = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(n: Network) { network = n; LanClient.network = n; onChange(true) }
            override fun onLost(n: Network) { if (network == n) { network = null; LanClient.network = null }; onChange(false) }
        }
        cb = c
        runCatching { cm.requestNetwork(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), c) }
            .onFailure { Log.w(TAG, "requestNetwork", it); cb = null }
    }

    fun release() {
        cb?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        cb = null; network = null; LanClient.network = null
    }

    companion object {
        fun onWifi(ctx: Context): Boolean {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            return cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
        }
    }
}

/**
 * Sends sealed messages to the paired device over Wi-Fi: tries the last address it answered on, then searches the
 * network for it (by pair id). [me] is "phone" or "watch".
 */
class LanPeerLink(private val ctx: Context, private val store: PairStore, private val me: String) {
    private val peerRole = if (me == Hello.PHONE) Hello.WATCH else Hello.PHONE
    @Volatile private var sealer: Sealer? = null
    @Volatile private var sealerFor: String? = null

    fun sealer(): Sealer? {
        val r = store.get() ?: return null
        if (sealerFor != r.pairId) { sealer = Sealer(r, me); sealerFor = r.pairId }
        return sealer
    }

    val paired get() = store.get() != null

    /** Sends one message and returns the opened reply. Throws when the peer can't be reached or refuses. */
    suspend fun send(type: String, body: JSONObject, searchMs: Long = 7_000): Sealer.Opened {
        val s = sealer() ?: throw LinkError(LinkError.NOT_PAIRED, "not paired over Wi-Fi")
        val r = store.get()!!
        store.lastAddress?.let { (h, p) ->
            try { return exchange(s, h, p, type, body) } catch (e: LinkError) { throw e } catch (_: Exception) { /* moved: search below */ }
        }
        val peer = LanClient.discover(ctx, searchMs, { it.role == peerRole && it.pairId == r.pairId }, stopAtFirst = true).firstOrNull()
            ?: throw Exception("the $peerRole isn't on this Wi-Fi network")
        return exchange(s, peer.host, peer.port, type, body)
    }

    private suspend fun exchange(s: Sealer, host: String, port: Int, type: String, body: JSONObject): Sealer.Opened {
        val reply = LanClient.request(host, port, s.seal(type, body))
        if (reply.optString("t") == "error") throw LinkError(reply.optString("code"), reply.optString("error"))
        val o = s.open(reply)
        store.lastAddress = host to port
        store.lastSeen = System.currentTimeMillis()
        return o
    }
}
