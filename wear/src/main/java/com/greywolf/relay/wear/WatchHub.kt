package com.greywolf.relay.wear

import android.content.Context
import com.greywolf.relay.link.DataLayer
import com.greywolf.relay.link.Hello
import com.greywolf.relay.link.LinkJson
import com.greywolf.relay.link.PairStore
import com.greywolf.relay.link.Paths
import com.greywolf.relay.link.Via
import com.greywolf.relay.link.WatchNote
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/** How the watch can hear from the phone right now. */
data class LinkStatus(
    val via: Via = Via.NONE,
    /** The phone's name as the link reports it. */
    val phone: String = "",
    /** Paired over Wi-Fi (the PIN pairing), with this phone's name. */
    val wifiPairedWith: String = "",
    val wifiLinkOn: Boolean = false,
    /** Wi-Fi link: the watch is on Wi-Fi and announcing itself. */
    val wifiUp: Boolean = false,
    /** Wi-Fi link paused because the watch is on its charger (it costs nothing to hold, but it was the suspect in a stuck charging screen). */
    val wifiPausedCharging: Boolean = false,
    val checkedAt: Long = 0,
) {
    val connected get() = via != Via.NONE
    val label get() = when (via) {
        Via.BLUETOOTH -> "Bluetooth"
        Via.CLOUD -> "Wi-Fi · cloud"
        Via.WIFI -> "Wi-Fi"
        Via.NONE -> "Not connected"
    }
}

/** The pairing screen's state. */
sealed interface PairUi {
    data object Off : PairUi
    data object WaitingForWifi : PairUi
    data class ShowPin(val pin: String, val expiresAt: Long, val address: String, val wrongTries: Int = 0) : PairUi
    data class Paired(val phone: String) : PairUi
    data class Failed(val message: String) : PairUi
}

/** Everything the watch app keeps and shows: recent notes, link status, pairing. One instance per process. */
object WatchHub {
    private const val MAX_NOTES = 30
    private lateinit var dir: File

    private val _notes = MutableStateFlow<List<WatchNote>>(emptyList())
    val notes: StateFlow<List<WatchNote>> = _notes.asStateFlow()

    private val _status = MutableStateFlow(LinkStatus())
    val status: StateFlow<LinkStatus> = _status.asStateFlow()

    private val _pair = MutableStateFlow<PairUi>(PairUi.Off)
    val pair: StateFlow<PairUi> = _pair.asStateFlow()

    fun init(ctx: Context) {
        if (::dir.isInitialized) return
        dir = ctx.filesDir
        _notes.value = runCatching { File(dir, "notes.json").takeIf { it.exists() }?.readText()?.let { LinkJson.notes(it) } }.getOrNull() ?: emptyList()
        val p = PairStore(ctx).get()
        _status.value = LinkStatus(wifiPairedWith = p?.peerName ?: "", wifiLinkOn = Prefs.wifiLink(ctx))
    }

    @Synchronized fun add(n: WatchNote) {
        val next = (listOf(n) + _notes.value.filterNot { it.id == n.id }).take(MAX_NOTES)
        _notes.value = next
        save(next)
    }

    @Synchronized fun remove(id: String) { _notes.value = _notes.value.filterNot { it.id == id }.also { save(it) } }

    @Synchronized fun clear() { _notes.value = emptyList(); save(emptyList()) }

    private fun save(l: List<WatchNote>) = runCatching {
        val tmp = File(dir, "notes.json.tmp"); tmp.writeText(LinkJson.notes(l)); tmp.renameTo(File(dir, "notes.json"))
    }

    fun setPair(p: PairUi) { _pair.value = p }

    fun updateStatus(f: (LinkStatus) -> LinkStatus) { _status.value = f(_status.value) }

    /** Asks the Data Layer whether Relay on a phone is reachable, and how; falls back to the Wi-Fi link's last contact. */
    suspend fun refresh(ctx: Context) {
        val phones = DataLayer.withCapability(ctx, Paths.CAP_PHONE)
        val store = PairStore(ctx)
        val rec = store.get()
        val recentWifi = rec != null && System.currentTimeMillis() - store.lastSeen < 5 * 60_000L
        val n = phones.firstOrNull()
        _status.value = _status.value.copy(
            via = n?.via ?: if (recentWifi) Via.WIFI else Via.NONE,
            phone = n?.name ?: if (recentWifi) rec!!.peerName else "",
            wifiPairedWith = rec?.peerName ?: "",
            wifiLinkOn = Prefs.wifiLink(ctx),
            checkedAt = System.currentTimeMillis(),
        )
        StatusTile.requestUpdate(ctx)
    }

    fun hello(ctx: Context) = Hello(Hello.WATCH, android.os.Build.MODEL ?: "Watch", BuildConfig.VERSION_CODE.toLong(), BuildConfig.VERSION_NAME,
        PairStore(ctx).get()?.pairId ?: "")
}

object Prefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("relay_wear", Context.MODE_PRIVATE)
    fun wifiLink(ctx: Context) = sp(ctx).getBoolean("wifi_link", false)
    fun setWifiLink(ctx: Context, on: Boolean) = sp(ctx).edit().putBoolean("wifi_link", on).apply()

    /** Records a Wi-Fi link start; true when it has started more than 6 times in 10 minutes (a restart loop). */
    fun noteStart(ctx: Context): Boolean {
        val now = System.currentTimeMillis()
        val l = (sp(ctx).getString("lan_starts", "") ?: "").split(',').mapNotNull { it.toLongOrNull() }.filter { now - it < 10 * 60_000L } + now
        sp(ctx).edit().putString("lan_starts", l.takeLast(10).joinToString(",")).commit()
        return l.size > 6
    }
}
