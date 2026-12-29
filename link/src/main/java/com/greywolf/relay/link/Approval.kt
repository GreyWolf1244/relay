package com.greywolf.relay.link

import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * "Approve on watch": the phone's lock screen asks the watch to unlock it.
 *
 * 1. Phone → watch  [ApprovalRequest]: a fresh random id (the nonce), a one-time 256-bit secret, the rule's name, when it
 *    was made and how long it lasts (default 60 s). It travels only over links that are already private: the Wearable
 *    Data Layer (delivered only between apps with this package name AND this signing key) or the PIN-paired Wi-Fi link
 *    (AES-256-GCM sealed).
 * 2. Watch → phone  [ApprovalReply] "shown" as soon as the prompt is on screen (the phone falls back to PIN if this
 *    doesn't arrive within [REACH_TIMEOUT_MS]), then "approve" or "deny". Every reply carries
 *    HMAC-SHA256(secret, id | decision | at), so only the device that received the request can answer it.
 * 3. The phone ([ApprovalBook]) accepts one decision per id, only before it expires, only with a valid MAC; anything
 *    else (unknown id, a replay, a late or forged answer) is refused. The watch ([ApprovalGate]) prompts once per id,
 *    refuses stale requests, and answers each id once.
 */
object Approvals {
    /** How long the phone waits for the watch to say the prompt is showing before it shows the PIN keypad. */
    const val REACH_TIMEOUT_MS = 3_000L
    const val DEFAULT_TTL_MS = 60_000L
    const val MIN_TTL_MS = 10_000L
    const val MAX_TTL_MS = 180_000L
    /** Clocks on the phone and watch may differ a little; beyond this a request is treated as stale. */
    const val MAX_SKEW_MS = 2 * 60_000L

    const val SHOWN = "shown"
    const val APPROVE = "approve"
    const val DENY = "deny"

    private val rnd = SecureRandom()

    fun newId(): String = ByteArray(16).also { rnd.nextBytes(it) }.b64()
    fun newSecret(): ByteArray = ByteArray(32).also { rnd.nextBytes(it) }

    fun mac(secret: ByteArray, id: String, decision: String, at: Long): String {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(secret, "HmacSHA256"))
        return m.doFinal("relay-approve|$id|$decision|$at".toByteArray(Charsets.UTF_8)).b64()
    }

    fun macOk(secret: ByteArray, r: ApprovalReply): Boolean = runCatching {
        MessageDigest.isEqual(mac(secret, r.id, r.decision, r.at).unb64(), r.mac.unb64())
    }.getOrDefault(false)
}

/** Phone → watch. [secret] is base64 (32 bytes); [mode] is "watch" or "both" (the watch says whether a PIN follows). */
data class ApprovalRequest(
    val id: String,
    val secret: String,
    val rule: String,
    val phone: String,
    val issuedAt: Long,
    val ttlMs: Long,
    val mode: String = "watch",
) {
    val expiresAt get() = issuedAt + ttlMs
}

/** Watch → phone. [decision] is [Approvals.SHOWN], [Approvals.APPROVE] or [Approvals.DENY]. */
data class ApprovalReply(val id: String, val decision: String, val at: Long, val mac: String)

object ApprovalJson {
    fun req(r: ApprovalRequest): JSONObject = JSONObject().put("id", r.id).put("s", r.secret).put("rule", r.rule).put("phone", r.phone)
        .put("at", r.issuedAt).put("ttl", r.ttlMs).put("mode", r.mode)

    fun req(o: JSONObject) = ApprovalRequest(o.optString("id"), o.optString("s"), o.optString("rule").take(80), o.optString("phone").take(40),
        o.optLong("at"), o.optLong("ttl"), o.optString("mode").ifBlank { "watch" })

    fun reply(r: ApprovalReply): JSONObject = JSONObject().put("id", r.id).put("d", r.decision).put("at", r.at).put("mac", r.mac)
    fun reply(o: JSONObject) = ApprovalReply(o.optString("id"), o.optString("d"), o.optLong("at"), o.optString("mac"))

    /** Phone → watch: take the prompt down (unlocked with the PIN, expired, or the lock went away). */
    fun cancel(id: String): JSONObject = JSONObject().put("id", id)
}

/** What the phone makes of a reply. */
sealed interface Verdict {
    val id: String
    data class Shown(override val id: String) : Verdict
    data class Approved(override val id: String) : Verdict
    data class Denied(override val id: String) : Verdict
    data class Refused(override val id: String, val why: String) : Verdict
}

/** The phone's record of approval requests it has sent. Thread-safe. */
class ApprovalBook(private val clock: () -> Long = System::currentTimeMillis) {
    private class Pending(val req: ApprovalRequest, val secret: ByteArray, var shown: Boolean = false, var decided: Boolean = false)
    private val pending = LinkedHashMap<String, Pending>()

    @Synchronized
    fun issue(rule: String, phone: String, ttlMs: Long = Approvals.DEFAULT_TTL_MS, mode: String = "watch"): ApprovalRequest {
        prune()
        val secret = Approvals.newSecret()
        val req = ApprovalRequest(Approvals.newId(), secret.b64(), rule, phone, clock(),
            ttlMs.coerceIn(Approvals.MIN_TTL_MS, Approvals.MAX_TTL_MS), mode)
        pending[req.id] = Pending(req, secret)
        return req
    }

    @Synchronized
    fun accept(r: ApprovalReply): Verdict {
        val p = pending[r.id] ?: return Verdict.Refused(r.id, "unknown or finished request")
        if (!Approvals.macOk(p.secret, r)) return Verdict.Refused(r.id, "signature didn't match")
        if (p.decided) return Verdict.Refused(r.id, "already answered (replay)")
        if (clock() > p.req.expiresAt) return Verdict.Refused(r.id, "expired")
        return when (r.decision) {
            Approvals.SHOWN -> if (p.shown) Verdict.Refused(r.id, "duplicate") else { p.shown = true; Verdict.Shown(r.id) }
            Approvals.APPROVE -> { p.decided = true; Verdict.Approved(r.id) }
            Approvals.DENY -> { p.decided = true; Verdict.Denied(r.id) }
            else -> Verdict.Refused(r.id, "unknown answer")
        }
    }

    /** The lock is done with this request (unlocked another way, timed out, asked again). Later replies are refused. */
    @Synchronized fun close(id: String) { pending[id]?.decided = true }

    @Synchronized fun isOpen(id: String) = pending[id]?.let { !it.decided && clock() <= it.req.expiresAt } ?: false

    private fun prune() {
        val now = clock()
        pending.entries.removeAll { now > it.value.req.expiresAt + 10 * 60_000L }
        while (pending.size > 32) pending.remove(pending.keys.first())
    }
}

/** The watch's side: prompt once per request, refuse stale ones, answer each id once. Thread-safe. */
class ApprovalGate(private val clock: () -> Long = System::currentTimeMillis) {
    sealed interface Admit {
        /** Show the prompt until [deadline] (watch clock). */
        data class Show(val req: ApprovalRequest, val deadline: Long) : Admit
        data class Ignore(val why: String) : Admit
    }

    private val seen = LinkedHashMap<String, Long>()
    private val answered = HashSet<String>()

    @Synchronized
    fun admit(req: ApprovalRequest): Admit {
        val now = clock()
        if (req.id.length < 16 || runCatching { req.secret.unb64().size }.getOrDefault(0) != 32) return Admit.Ignore("malformed")
        if (req.ttlMs !in Approvals.MIN_TTL_MS..Approvals.MAX_TTL_MS) return Admit.Ignore("bad lifetime")
        if (seen.containsKey(req.id)) return Admit.Ignore("already seen (replay)")
        if (req.issuedAt - now > Approvals.MAX_SKEW_MS) return Admit.Ignore("from the future")
        if (now > req.expiresAt + Approvals.MAX_SKEW_MS) return Admit.Ignore("expired")
        seen[req.id] = now
        while (seen.size > 64) seen.remove(seen.keys.first())
        // never longer than the request's own lifetime from now, so a phone clock running behind can't stretch it
        val deadline = minOf(now + req.ttlMs, maxOf(req.expiresAt, now + Approvals.MIN_TTL_MS))
        return Admit.Show(req, deadline)
    }

    /** Builds the signed reply, or null if this id was already decided (only one approve/deny per request). */
    @Synchronized
    fun reply(req: ApprovalRequest, decision: String): ApprovalReply? {
        if (decision != Approvals.SHOWN) { if (!answered.add(req.id)) return null }
        val at = clock()
        val secret = runCatching { req.secret.unb64() }.getOrNull() ?: return null
        return ApprovalReply(req.id, decision, at, Approvals.mac(secret, req.id, decision, at))
    }
}
