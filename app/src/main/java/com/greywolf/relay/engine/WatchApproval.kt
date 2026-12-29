package com.greywolf.relay.engine

import android.content.Context
import android.os.Build
import android.util.Log
import com.greywolf.relay.link.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/**
 * The phone's half of "Approve on watch". Sends an [ApprovalRequest] over every link at once (Data Layer and the
 * PIN-paired Wi-Fi link; the watch ignores the second copy by id), and turns the watch's signed replies into
 * [Verdict]s through the [ApprovalBook] (one decision per id, before expiry, valid MAC only).
 */
object WatchApproval {
    private const val TAG = "RelayApprove"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val book = ApprovalBook()

    private val _verdicts = MutableSharedFlow<Verdict>(extraBufferCapacity = 16)
    val verdicts: SharedFlow<Verdict> = _verdicts.asSharedFlow()

    /** How the request went out. [via] is the first link that took it, or null. */
    data class Sent(val via: Via?, val noWatch: Boolean, val detail: String)

    fun issue(ctx: Context, rule: String, ttlMs: Long, both: Boolean): ApprovalRequest =
        book.issue(rule.ifBlank { "Relay lock" }, Build.MODEL ?: "Phone", ttlMs, if (both) "both" else "watch")

    suspend fun send(ctx: Context, req: ApprovalRequest): Sent = coroutineScope {
        val app = ctx.applicationContext
        val bytes = LinkJson.bytes(ApprovalJson.req(req))
        val pairs = PairStore(app)
        val dl = async {
            for (n in DataLayer.withCapability(app, Paths.CAP_WATCH, timeoutMs = 2_500)) {
                try { DataLayer.send(app, n.id, Paths.APPROVE_REQ, bytes, timeoutMs = 2_500); return@async n.via } catch (e: Exception) { Log.d(TAG, "dl: ${e.message}") }
            }
            null
        }
        val wifi = async {
            if (pairs.get() == null) return@async null
            try {
                val r = LanPeerLink(app, pairs, Hello.PHONE).send("approve_req", ApprovalJson.req(req), searchMs = 2_500)
                if (r.type == "approve_reply") onReply(ApprovalJson.reply(r.body))
                Via.WIFI
            } catch (e: Exception) { Log.d(TAG, "wifi: ${e.message}"); null }
        }
        val got = listOf(dl, wifi).awaitAll()
        val via = got.firstOrNull { it != null }
        if (via != null) return@coroutineScope Sent(via, false, "asked via ${via.label}")
        val noWatch = pairs.get() == null && DataLayer.connected(app, 1_500).isEmpty()
        Sent(null, noWatch, if (noWatch) "no watch paired" else "watch not reachable")
    }

    fun onReply(r: ApprovalReply) {
        val v = book.accept(r)
        if (v is Verdict.Refused) Log.w(TAG, "refused reply ${r.decision}: ${v.why}")
        _verdicts.tryEmit(v)
    }

    /** Best effort: take the prompt off the watch (unlocked with the PIN, asked again, or the lock went away). */
    fun cancel(ctx: Context, id: String) {
        book.close(id)
        val app = ctx.applicationContext
        scope.launch {
            val bytes = LinkJson.bytes(ApprovalJson.cancel(id))
            DataLayer.withCapability(app, Paths.CAP_WATCH, timeoutMs = 3_000).forEach { runCatching { DataLayer.send(app, it.id, Paths.APPROVE_CANCEL, bytes, 4_000) } }
            val pairs = PairStore(app)
            if (pairs.get() != null) runCatching { LanPeerLink(app, pairs, Hello.PHONE).send("approve_cancel", ApprovalJson.cancel(id), searchMs = 3_000) }
        }
    }
}
