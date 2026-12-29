package com.greywolf.relay.core

/**
 * Everything about how a "Lock screen with PIN" looks and behaves, read from the block's params (pure Kotlin, so the
 * lock screen, the editor's live preview and the unit tests share it). Missing keys fall back to the 1.0 look, so
 * locks made before 1.2 keep working unchanged (any-length PIN with an Unlock button).
 */
data class LockStyle(
    // Look
    val bg: String = "solid",            // solid | gradient | photo
    val bgColor: String = "night",       // key in LockPalette.solids
    val bgGradient: String = "aurora",   // key in LockPalette.gradients
    val bgPhoto: String = "",            // file name in the app's files dir (lock_bg/…)
    val blur: Int = 40,                  // 0–100
    val dim: Int = 45,                   // 0–100
    val accent: String = "blue",         // key in LockPalette.accents
    val clock: String = "large",         // large | minimal | off
    val showDate: Boolean = true,
    // Text
    val title: String = "",
    val message: String = "Phone's resting.",
    val owner: String = "",
    // Keypad
    val pinLen: Int = 0,                 // 0 = any length 4–12 (1.0 locks); 4–8 = fixed, unlocks as the last digit lands
    val keys: String = "round",          // round | minimal
    val shuffle: Boolean = false,
    val haptics: Boolean = true,
    val hideDigits: Boolean = true,
    // Behavior
    val tries: Int = 5,
    val waitSec: Int = 30,
    // Unlock method
    val method: UnlockMethod = UnlockMethod.PIN,
    val watchTtlSec: Int = 60,
) {
    companion object {
        val TRY_CHOICES = listOf(3, 5, 8, 10)
        val WAIT_CHOICES = listOf(15, 30, 60, 300, 600)
        val TTL_CHOICES = listOf(30, 60, 120)

        fun from(p: Map<String, String>): LockStyle {
            fun s(k: String, d: String) = p[k]?.takeIf { it.isNotBlank() } ?: d
            fun i(k: String, d: Int) = p[k]?.toIntOrNull() ?: d
            fun b(k: String, d: Boolean) = when (p[k]) { "yes" -> true; "no" -> false; else -> d }
            return LockStyle(
                bg = s("bg", "solid").let { if (it in listOf("solid", "gradient", "photo")) it else "solid" },
                bgColor = s("bgColor", "night").let { if (it in LockPalette.solids) it else "night" },
                bgGradient = s("bgGradient", "aurora").let { if (it in LockPalette.gradients) it else "aurora" },
                bgPhoto = s("bgPhoto", ""),
                blur = i("bgBlur", 40).coerceIn(0, 100),
                dim = i("bgDim", 45).coerceIn(0, 100),
                accent = s("accent", "blue").let { if (it in LockPalette.accents) it else "blue" },
                clock = s("clock", "large").let { if (it in listOf("large", "minimal", "off")) it else "large" },
                showDate = b("date", true),
                title = p["title"].orEmpty(),
                message = p["message"] ?: "Phone's resting.",
                owner = p["owner"].orEmpty(),
                pinLen = i("pinLen", 0).let { if (it in 4..8) it else 0 },
                keys = s("keys", "round").let { if (it == "minimal") it else "round" },
                shuffle = b("shuffle", false),
                haptics = b("haptics", true),
                hideDigits = b("hide", true),
                tries = i("tries", 5).coerceIn(3, 10),
                waitSec = i("wait", 30).coerceIn(10, 3600),
                method = UnlockMethod.of(p["unlock"]),
                watchTtlSec = i("watchTtl", 60).coerceIn(10, 180),
            )
        }

        /** The keys [from] reads (everything except the PIN hash). */
        val KEYS = listOf("bg", "bgColor", "bgGradient", "bgPhoto", "bgBlur", "bgDim", "accent", "clock", "date", "title", "message", "owner",
            "pinLen", "keys", "shuffle", "haptics", "hide", "tries", "wait", "unlock", "watchTtl", "auto")
    }

    /** The PIN dots to draw: the fixed length, or the typed length (at least 4) for an any-length PIN. */
    fun dots(typed: Int) = if (pinLen > 0) pinLen else maxOf(4, typed)
    val maxDigits get() = if (pinLen > 0) pinLen else 12
    /** Fixed-length PINs unlock as the last digit lands; any-length ones need the Unlock button. */
    val autoSubmit get() = pinLen > 0
}

enum class UnlockMethod(val key: String, val label: String) {
    PIN("pin", "PIN only"),
    WATCH("watch", "Approve on watch"),
    BOTH("both", "Watch and PIN");

    val usesWatch get() = this != PIN

    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: PIN }
}

/** Colours the lock can wear (ARGB). */
object LockPalette {
    val solids = linkedMapOf(
        "night" to 0xFF0A0B0F, "slate" to 0xFF1B1F27, "navy" to 0xFF0D1B33, "forest" to 0xFF0F2219, "plum" to 0xFF241430, "ember" to 0xFF2A1410,
    )
    val solidNames = mapOf("night" to "Night", "slate" to "Slate", "navy" to "Navy", "forest" to "Forest", "plum" to "Plum", "ember" to "Ember")

    /** Top → bottom. */
    val gradients = linkedMapOf(
        "aurora" to listOf(0xFF0B1631, 0xFF13324A, 0xFF0E3B33),
        "dusk" to listOf(0xFF1A1033, 0xFF3A1D4A, 0xFF5A2A3A),
        "ocean" to listOf(0xFF04121F, 0xFF0B2E4F, 0xFF155A7A),
        "ember" to listOf(0xFF140A08, 0xFF3A160E, 0xFF6A2A12),
        "mono" to listOf(0xFF0A0B0F, 0xFF1A1D24, 0xFF2C3039),
        "mint" to listOf(0xFF07140F, 0xFF0F3326, 0xFF1F5A44),
    )
    val gradientNames = mapOf("aurora" to "Aurora", "dusk" to "Dusk", "ocean" to "Ocean", "ember" to "Ember", "mono" to "Graphite", "mint" to "Mint")

    val accents = linkedMapOf(
        "blue" to 0xFF8AB0FF, "mint" to 0xFF8FE3B6, "amber" to 0xFFF0C36A, "red" to 0xFFFF8F87, "violet" to 0xFFC3A6FF, "white" to 0xFFECEEF3,
    )
}

/** Wrong-PIN lockout: after [tries] wrong PINs in a row, wait [waitMs]. */
class Lockout(private val tries: Int, private val waitMs: Long) {
    var wrong = 0; private set
    var until = 0L; private set

    fun blockedFor(now: Long): Long = (until - now).coerceAtLeast(0)

    /** A wrong PIN: returns how long to wait now (0 = may try again). */
    fun miss(now: Long): Long {
        wrong++
        if (wrong >= tries) { wrong = 0; until = now + waitMs; return waitMs }
        return 0
    }

    fun hit() { wrong = 0; until = 0 }
    val left get() = tries - wrong
}

/**
 * The lock screen's watch side, as a pure state machine (unit-tested for timing). The lock overlay feeds it events
 * and a 250 ms tick; [LockGate] decides when the phone may open.
 */
sealed interface WatchAsk {
    /** Nothing asked (PIN-only lock). */
    data object Off : WatchAsk
    /** Request sent at [since]; the watch hasn't said the prompt is up yet. */
    data class Reaching(val since: Long) : WatchAsk
    /** The watch shows "Unlock phone?" until [deadline]. */
    data class Waiting(val deadline: Long) : WatchAsk
    data object Approved : WatchAsk
    data class Fallback(val why: Why, val lateShown: Boolean = false) : WatchAsk

    enum class Why { NO_WATCH, NOT_CONNECTED, TIMED_OUT, DENIED, CHOSE_PIN }
}

object WatchFlow {
    const val REACH_TIMEOUT_MS = com.greywolf.relay.link.Approvals.REACH_TIMEOUT_MS

    fun start(now: Long, hasWatch: Boolean): WatchAsk = if (hasWatch) WatchAsk.Reaching(now) else WatchAsk.Fallback(WatchAsk.Why.NO_WATCH)

    fun tick(s: WatchAsk, now: Long): WatchAsk = when (s) {
        is WatchAsk.Reaching -> if (now - s.since >= REACH_TIMEOUT_MS) WatchAsk.Fallback(WatchAsk.Why.NOT_CONNECTED) else s
        is WatchAsk.Waiting -> if (now >= s.deadline) WatchAsk.Fallback(WatchAsk.Why.TIMED_OUT) else s
        else -> s
    }

    /** Every link failed (no watch reachable at all): don't wait out the 3 s. */
    fun sendFailed(s: WatchAsk): WatchAsk = if (s is WatchAsk.Reaching) WatchAsk.Fallback(WatchAsk.Why.NOT_CONNECTED) else s

    fun shown(s: WatchAsk, deadline: Long): WatchAsk = when (s) {
        is WatchAsk.Reaching -> WatchAsk.Waiting(deadline)
        // it reached the watch after we gave up waiting: keep the keypad, but say the watch is asking now
        is WatchAsk.Fallback -> if (s.why == WatchAsk.Why.NOT_CONNECTED) s.copy(lateShown = true) else s
        else -> s
    }

    fun approved(s: WatchAsk): WatchAsk = when (s) {
        is WatchAsk.Reaching, is WatchAsk.Waiting -> WatchAsk.Approved
        // a late approval still counts while the request is open (the phone checks expiry and the signature)
        is WatchAsk.Fallback -> if (s.why == WatchAsk.Why.NOT_CONNECTED || s.why == WatchAsk.Why.CHOSE_PIN) WatchAsk.Approved else s
        else -> s
    }

    fun denied(s: WatchAsk): WatchAsk = if (s is WatchAsk.Approved || s is WatchAsk.Off) s else WatchAsk.Fallback(WatchAsk.Why.DENIED)

    fun usePin(s: WatchAsk): WatchAsk = if (s is WatchAsk.Reaching || s is WatchAsk.Waiting) WatchAsk.Fallback(WatchAsk.Why.CHOSE_PIN) else s

    /** The keypad is visible (PIN typed alone, or as the second factor). */
    fun keypadVisible(m: UnlockMethod, s: WatchAsk): Boolean = when (m) {
        UnlockMethod.PIN, UnlockMethod.BOTH -> true
        UnlockMethod.WATCH -> s is WatchAsk.Fallback
    }

    /** One short line under the clock, or null. */
    fun line(m: UnlockMethod, s: WatchAsk): String? = when (s) {
        WatchAsk.Off -> null
        is WatchAsk.Reaching, is WatchAsk.Waiting -> if (m == UnlockMethod.BOTH) "Approve on your watch, then enter your PIN" else "Check your watch"
        WatchAsk.Approved -> if (m == UnlockMethod.BOTH) "Watch approved — enter your PIN" else "Approved on your watch"
        is WatchAsk.Fallback -> when (s.why) {
            WatchAsk.Why.NO_WATCH -> if (m == UnlockMethod.BOTH) "No watch paired — PIN only" else "No watch paired — enter PIN"
            WatchAsk.Why.NOT_CONNECTED -> when {
                s.lateShown && m == UnlockMethod.BOTH -> "Your watch is asking now — approve it there, then enter your PIN"
                s.lateShown -> "Your watch is asking now — approve there, or enter PIN"
                m == UnlockMethod.BOTH -> "Watch not connected — PIN only"
                else -> "Watch not connected — enter PIN"
            }
            WatchAsk.Why.TIMED_OUT -> if (m == UnlockMethod.BOTH) "No answer from your watch — ask again" else "No answer from your watch — enter PIN"
            WatchAsk.Why.DENIED -> if (m == UnlockMethod.BOTH) "Denied on your watch" else "Denied on your watch — enter PIN"
            WatchAsk.Why.CHOSE_PIN -> null
        }
    }
}

/** When may the phone open? */
object LockGate {
    /**
     * - PIN only: the right PIN.
     * - Approve on watch: the watch's approval, or the right PIN (always there as the fallback).
     * - Watch and PIN: both. If the watch can't be reached at all (none paired / not connected within 3 s, and it
     *   didn't come through late) the PIN alone opens it, and the screen says so. A denial or an unanswered prompt
     *   keeps it shut until the watch is asked again.
     */
    fun opens(m: UnlockMethod, s: WatchAsk, pinOk: Boolean): Boolean = when (m) {
        UnlockMethod.PIN -> pinOk
        UnlockMethod.WATCH -> s == WatchAsk.Approved || pinOk
        UnlockMethod.BOTH -> pinOk && (s == WatchAsk.Approved || watchUnreachable(s))
    }

    fun watchUnreachable(s: WatchAsk) = s is WatchAsk.Fallback && !s.lateShown &&
        (s.why == WatchAsk.Why.NO_WATCH || s.why == WatchAsk.Why.NOT_CONNECTED)

    /** In "Watch and PIN", a right PIN that can't open yet: what to say. */
    fun pinOkButWaiting(m: UnlockMethod, s: WatchAsk): String? =
        if (m == UnlockMethod.BOTH && !opens(m, s, true)) when (s) {
            is WatchAsk.Fallback -> if (s.why == WatchAsk.Why.DENIED) "PIN right, but your watch denied it. Ask again." else "PIN right. Now approve on your watch."
            else -> "PIN right. Now approve on your watch."
        } else null
}

/** Keypad order: 1–9, blank, 0, delete, optionally shuffled (a fresh order each time the lock shows). */
object Keypad {
    fun order(shuffle: Boolean, seed: Long): List<String> {
        val digits = (1..9).map { it.toString() } + "0"
        val d = if (shuffle) digits.shuffled(java.util.Random(seed)) else digits
        return d.take(9) + "" + d[9] + "⌫"
    }
}
