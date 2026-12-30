package com.greywolf.relay.link

import org.json.JSONObject
import java.security.SecureRandom

/**
 * A one-use PIN made on the watch ("One-use PIN" on the watch's home screen) and handed to the phone, which keeps
 * only its salted hash. It opens any Relay lock on the phone once. The watch shows the PIN only after the phone
 * confirms it saved it.
 *
 * It travels over the same private links as everything else: the Data Layer (only between apps with this package
 * and signing key) or the PIN-paired Wi-Fi link (AES-256-GCM sealed, timestamped, one-time nonces). The phone also
 * refuses a grant id it has seen before, so a replayed message can't bring a used PIN back.
 */
data class OneUseGrant(
    val id: String,
    val pin: String,
    /** How long it lasts, counted on the phone's clock from when the phone gets it. */
    val ttlMs: Long,
    /** When the watch made it (epoch ms). */
    val at: Long,
    val label: String = "From watch",
)

/** The phone's answer: saved (with the phone's expiry time) or refused (and why). */
data class OneUseAck(val id: String, val ok: Boolean, val expiresAt: Long = 0, val why: String = "", val phone: String = "")

object OneUseLink {
    const val PIN_LEN = 6
    const val MAX_TTL_MS = 24 * 3_600_000L
    /** A grant older (or further in the future) than this by the phone's clock is refused. */
    const val MAX_SKEW_MS = 10 * 60_000L
    private val rnd = SecureRandom()

    /** A random 6-digit PIN that isn't a run (111111) or a straight (123456 / 654321). */
    fun newPin(len: Int = PIN_LEN): String {
        while (true) {
            val p = buildString { repeat(len) { append(rnd.nextInt(10)) } }
            val steps = p.zipWithNext { a, b -> b - a }.toSet()
            if (p.toSet().size > 1 && steps != setOf(1) && steps != setOf(-1)) return p
        }
    }

    fun newId(): String = ByteArray(12).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }

    /** Why the phone should refuse [g], or null if it's fine. */
    fun problem(g: OneUseGrant, now: Long, seen: (String) -> Boolean): String? = when {
        g.id.length < 8 -> "bad id"
        seen(g.id) -> "already used"
        g.pin.length !in 4..8 || !g.pin.all { it.isDigit() } -> "bad PIN"
        g.ttlMs <= 0 || g.ttlMs > MAX_TTL_MS -> "bad expiry"
        kotlin.math.abs(now - g.at) > MAX_SKEW_MS -> "too old (check the watch's clock)"
        else -> null
    }

    fun grant(g: OneUseGrant): JSONObject = JSONObject().put("id", g.id).put("pin", g.pin).put("ttl", g.ttlMs).put("at", g.at).put("label", g.label)
    fun grant(o: JSONObject) = OneUseGrant(o.optString("id"), o.optString("pin"), o.optLong("ttl"), o.optLong("at"), o.optString("label").ifBlank { "From watch" }.take(40))

    fun ack(a: OneUseAck): JSONObject = JSONObject().put("id", a.id).put("ok", a.ok).put("exp", a.expiresAt).put("why", a.why).put("phone", a.phone)
    fun ack(o: JSONObject) = OneUseAck(o.optString("id"), o.optBoolean("ok"), o.optLong("exp"), o.optString("why"), o.optString("phone"))
}
