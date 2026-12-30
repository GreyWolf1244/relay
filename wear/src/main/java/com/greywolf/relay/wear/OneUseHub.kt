package com.greywolf.relay.wear

import android.content.Context
import com.greywolf.relay.link.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/** The watch's "One-use PIN" screen. The PIN is only shown once the phone has said it saved it. */
sealed interface OneUseUi {
    data object Idle : OneUseUi
    data object Sending : OneUseUi
    data class Ready(val pin: String, val expiresAt: Long, val phone: String, val via: Via) : OneUseUi
    data class Failed(val message: String) : OneUseUi
}

/**
 * Makes a one-use PIN on the watch and hands it to the phone (Data Layer first, then the Wi-Fi link), waiting for the
 * phone's answer. The PIN never leaves this screen's memory except to the phone, and it's forgotten when you leave.
 */
object OneUseHub {
    private val _ui = MutableStateFlow<OneUseUi>(OneUseUi.Idle)
    val ui: StateFlow<OneUseUi> = _ui.asStateFlow()
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<OneUseAck>>()

    fun reset() { _ui.value = OneUseUi.Idle }

    /** The phone's answer over the Data Layer. */
    fun onAck(a: OneUseAck) { waiting.remove(a.id)?.complete(a) }

    suspend fun make(ctx: Context, ttlMs: Long) {
        if (_ui.value == OneUseUi.Sending) return
        _ui.value = OneUseUi.Sending
        val g = OneUseGrant(OneUseLink.newId(), OneUseLink.newPin(), ttlMs, System.currentTimeMillis())
        var refused: String? = null
        // 1) Data Layer (Bluetooth, or cloud through Google), only reaches the phone this watch is paired to
        for (n in DataLayer.withCapability(ctx, Paths.CAP_PHONE, 4_000)) {
            val d = CompletableDeferred<OneUseAck>().also { waiting[g.id] = it }
            val sent = runCatching { DataLayer.send(ctx, n.id, Paths.ONE_USE, LinkJson.bytes(OneUseLink.grant(g)), 6_000) }.isSuccess
            val a = if (sent) withTimeoutOrNull(6_000) { d.await() } else null
            waiting.remove(g.id)
            if (a != null) { if (a.ok) { done(g, a, n.via); return } else refused = a.why }
        }
        // 2) the PIN-paired Wi-Fi link
        val lan = LanPeerLink(ctx, PairStore(ctx), Hello.WATCH)
        if (refused == null && lan.paired) runCatching { lan.send("one_use", OneUseLink.grant(g), searchMs = 5_000) }.getOrNull()?.let { r ->
            val a = OneUseLink.ack(r.body)
            if (a.ok) { done(g, a, Via.WIFI); return } else refused = a.why
        }
        _ui.value = OneUseUi.Failed(if (refused != null) "Your phone said no: $refused." else "Couldn't reach your phone, so no PIN was made. Check the connection and try again.")
    }

    private fun done(g: OneUseGrant, a: OneUseAck, via: Via) {
        _ui.value = OneUseUi.Ready(g.pin, if (a.expiresAt > 0) a.expiresAt else System.currentTimeMillis() + g.ttlMs, a.phone, via)
    }
}
