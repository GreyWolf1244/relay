package com.greywolf.relay.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** What the phone looks like right now (read by conditions). Built by the Android engine; plain data for tests. */
data class Snapshot(
    /** Connected Bluetooth devices: addresses (upper case) and names. */
    val btDevices: Map<String, String> = emptyMap(),
    val wifiOn: Boolean = false,
    /** Current Wi-Fi network name without quotes, or null when not on Wi-Fi / unknown. */
    val ssid: String? = null,
    val charging: Boolean = false,
    val battery: Int = 100,
    /** Minutes since local midnight. */
    val minuteOfDay: Int = 0,
    /** 1 = Monday … 7 = Sunday. */
    val isoDay: Int = 1,
    val headphones: Boolean = false,
    /** normal | vibrate | silent */
    val ringer: String = "normal",
    val screenOn: Boolean = true,
    val mediaPlaying: Boolean = false,
    val vars: Map<String, String> = emptyMap(),
)

/** Something that happened: what triggers listen for. */
data class Event(val type: String, val data: Map<String, String> = emptyMap()) {
    fun d(k: String) = data[k] ?: ""

    companion object {
        // types
        const val BT_CONNECT = "bt_connect"
        const val BT_DISCONNECT = "bt_disconnect"
        const val WIFI_CONNECT = "wifi_connect"
        const val WIFI_DISCONNECT = "wifi_disconnect"
        const val WIFI_STATE = "wifi_state"
        const val POWER = "power"
        const val BATTERY = "battery"
        const val TIME = "time"
        const val HEADPHONES = "headphones"
        const val SCREEN = "screen"
        const val APP = "app"
        const val NOTIFICATION = "notification"
        const val BOOT = "boot"
        const val MANUAL = "manual"
    }
}

data class CondResult(val ok: Boolean, val lines: List<String>)

/** Evaluates condition trees against a [Snapshot]. Each leaf adds a "✓ / ✗ sentence" line for the run log. */
object Evaluator {
    fun eval(c: Cond, s: Snapshot): CondResult {
        val lines = mutableListOf<String>()
        val ok = evalInto(c, s, lines, 0, root = true)
        return CondResult(ok, lines)
    }

    private fun evalInto(c: Cond, s: Snapshot, out: MutableList<String>, depth: Int, root: Boolean = false): Boolean {
        val pad = "  ".repeat(depth)
        return when (c) {
            is Cond.Leaf -> {
                val raw = leaf(c.block, s)
                val v = raw != c.negate
                out += "$pad${if (v) "✓" else "✗"} ${if (c.negate) "not " else ""}${Catalog.sentence(c.block)}"
                v
            }
            is Cond.Group -> {
                if (c.children.isEmpty()) return !c.negate
                val header = !root || c.negate
                if (header) out += "$pad${if (c.negate) "NOT " else ""}${if (c.all) "ALL of" else "ANY of"}:"
                // evaluate every child (no short-circuit) so the log explains the whole decision
                val vals = c.children.map { evalInto(it, s, out, if (header) depth + 1 else depth) }
                val raw = if (c.all) vals.all { it } else vals.any { it }
                raw != c.negate
            }
        }
    }

    fun leaf(b: Block, s: Snapshot): Boolean = when (b.type) {
        "c_bt" -> {
            val dev = b.p("device")
            if (dev.isBlank()) s.btDevices.isNotEmpty()
            else s.btDevices.keys.any { it.equals(dev, true) } || s.btDevices.values.any { it.equals(b.p("deviceName").ifBlank { dev }, true) }
        }
        "c_wifi_state" -> s.wifiOn == (b.p("state").ifBlank { "off" } == "on")
        "c_ssid" -> {
            val want = b.p("ssid").trim()
            if (want.isEmpty()) s.ssid != null else s.ssid?.equals(want, ignoreCase = false) == true
        }
        "c_charging" -> s.charging == (b.p("state") != "no")
        "c_battery" -> s.battery in b.int("min", 0)..b.int("max", 100)
        "c_time" -> inWindow(s.minuteOfDay, s.isoDay, Clock.parse(b.p("from"), 1320), Clock.parse(b.p("to"), 420), b.int("days", Days.ALL))
        "c_headphones" -> s.headphones == (b.p("state") != "no")
        "c_ringer" -> s.ringer == b.p("mode").ifBlank { "normal" }
        "c_screen" -> s.screenOn == (b.p("state").ifBlank { "on" } == "on")
        "c_media" -> s.mediaPlaying == (b.p("state") != "no")
        "c_var" -> compare(s.vars[b.p("name").trim()] ?: "", b.p("op").ifBlank { "eq" }, b.p("value"))
        else -> false
    }

    /**
     * Time window [from, to). When it crosses midnight (22:00–07:00) the part after midnight belongs to the day it
     * started on, so "Fri 22:00–07:00" still holds at Sat 03:00.
     */
    fun inWindow(now: Int, isoDay: Int, from: Int, to: Int, days: Int): Boolean {
        if (from == to) return Days.has(days, isoDay)
        return if (from < to) now in from until to && Days.has(days, isoDay)
        else if (now >= from) Days.has(days, isoDay)
        else now < to && Days.has(days, if (isoDay == 1) 7 else isoDay - 1)
    }

    fun compare(actual: String, op: String, value: String): Boolean {
        val a = actual.trim().toDoubleOrNull()
        val v = value.trim().toDoubleOrNull()
        return when (op) {
            "eq" -> if (a != null && v != null) a == v else actual == value
            "ne" -> if (a != null && v != null) a != v else actual != value
            "gt" -> a != null && v != null && a > v
            "lt" -> a != null && v != null && a < v
            "has" -> actual.contains(value, ignoreCase = true)
            else -> false
        }
    }
}

/** Does this trigger block fire for this event? */
object Triggers {
    fun matches(t: Block, e: Event): Boolean {
        if (t.type != e.type) return false
        return when (t.type) {
            Event.BT_CONNECT, Event.BT_DISCONNECT -> {
                val dev = t.p("device")
                dev.isBlank() || dev.equals(e.d("address"), true) || (t.p("deviceName").isNotBlank() && t.p("deviceName") == e.d("name"))
            }
            Event.WIFI_CONNECT, Event.WIFI_DISCONNECT -> t.p("ssid").isBlank() || t.p("ssid").trim() == e.d("ssid")
            Event.WIFI_STATE -> t.p("state").ifBlank { "off" } == e.d("state")
            Event.POWER -> t.p("state").ifBlank { "plugged" } == e.d("state")
            Event.BATTERY -> {
                val prev = e.d("prev").toIntOrNull() ?: return false
                val now = e.d("level").toIntOrNull() ?: return false
                val l = t.int("level", 20)
                if (t.p("dir") == "above") prev < l && now >= l else prev > l && now <= l
            }
            Event.TIME -> e.d("uid") == t.uid
            Event.HEADPHONES -> t.p("state").ifBlank { "connected" } == e.d("state")
            Event.SCREEN -> t.p("state").ifBlank { "unlocked" } == e.d("state")
            Event.APP -> t.p("pkg") == e.d("pkg") && t.p("event").ifBlank { "opened" } == e.d("event")
            Event.NOTIFICATION -> (t.p("pkg").isBlank() || t.p("pkg") == e.d("pkg")) &&
                (t.p("contains").isBlank() || e.d("text").contains(t.p("contains").trim(), ignoreCase = true))
            Event.BOOT -> true
            Event.MANUAL -> true
            else -> false
        }
    }

    /** A short phrase for the log: why the rule woke up. */
    fun describe(e: Event): String = when (e.type) {
        Event.BT_CONNECT -> "${e.d("name").ifBlank { e.d("address") }} connected"
        Event.BT_DISCONNECT -> "${e.d("name").ifBlank { e.d("address") }} disconnected"
        Event.WIFI_CONNECT -> "joined Wi-Fi ${e.d("ssid")}"
        Event.WIFI_DISCONNECT -> "left Wi-Fi ${e.d("ssid")}"
        Event.WIFI_STATE -> "Wi-Fi turned ${e.d("state")}"
        Event.POWER -> if (e.d("state") == "plugged") "charger plugged in" else "charger unplugged"
        Event.BATTERY -> "battery ${e.d("prev")}% → ${e.d("level")}%"
        Event.TIME -> "scheduled time"
        Event.HEADPHONES -> "headphones ${e.d("state")}"
        Event.SCREEN -> if (e.d("state") == "unlocked") "phone unlocked" else "screen ${e.d("state")}"
        Event.APP -> "${e.d("name").ifBlank { e.d("pkg") }} ${e.d("event")}"
        Event.NOTIFICATION -> "notification from ${e.d("name").ifBlank { e.d("pkg") }}"
        Event.BOOT -> "phone started"
        Event.MANUAL -> e.d("source").ifBlank { "run by hand" }
        else -> e.type
    }

    /**
     * Next time (epoch ms) a time trigger fires at or after [fromMs] + 1 s. [zoneOffsetAt] maps an instant to its
     * local offset in ms so tests can pin the zone; the Android side uses the device zone.
     */
    fun nextTime(t: Block, fromMs: Long, zone: java.time.ZoneId): Long {
        val minute = Clock.parse(t.p("time"), 1350)
        val days = t.int("days", Days.ALL)
        val start = java.time.Instant.ofEpochMilli(fromMs).atZone(zone)
        for (i in 0..7) {
            val d = start.toLocalDate().plusDays(i.toLong())
            val at = d.atTime(minute / 60, minute % 60).atZone(zone)
            if (at.toInstant().toEpochMilli() > fromMs + 999 && Days.has(days, d.dayOfWeek.value)) return at.toInstant().toEpochMilli()
        }
        return start.plusDays(1).toInstant().toEpochMilli()
    }
}

/** {battery}, {time}, {ssid} and {any_variable} inside action text. Unknown names are left as typed. */
object Interp {
    private val re = Regex("\\{([A-Za-z_][A-Za-z0-9_]*)\\}")
    fun apply(text: String, s: Snapshot): String = re.replace(text) { m ->
        val k = m.groupValues[1]
        when (k) {
            "battery" -> s.battery.toString()
            "time" -> Clock.label(s.minuteOfDay)
            "ssid" -> s.ssid ?: "no Wi-Fi"
            else -> s.vars[k] ?: m.value
        }
    }
}

/** Salted PBKDF2 for lock PINs. Stored as "pbkdf2$<iterations>$<salt hex>$<hash hex>"; the PIN itself is never kept. */
object PinHash {
    private const val ITER = 20_000
    fun hash(pin: String, salt: ByteArray = ByteArray(16).also { SecureRandom().nextBytes(it) }, iter: Int = ITER): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iter, 256)
        val out = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return "pbkdf2$$iter$${salt.hex()}$${out.hex()}"
    }

    fun verify(pin: String, stored: String): Boolean {
        val p = stored.split("$")
        if (p.size != 4 || p[0] != "pbkdf2") return false
        val iter = p[1].toIntOrNull() ?: return false
        val again = hash(pin, p[2].unhex(), iter).split("$")[3]
        return MessageDigest.isEqual(again.toByteArray(), p[3].toByteArray())
    }

    fun isSet(stored: String) = stored.startsWith("pbkdf2$")
    fun validPin(pin: String) = pin.length in 4..12 && pin.all { it.isDigit() }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
    private fun String.unhex() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}

// ---------------- Runner ----------------

data class PerformResult(val ok: Boolean, val message: String = "", val output: String? = null) {
    companion object {
        fun ok(msg: String = "") = PerformResult(true, msg)
        fun fail(msg: String) = PerformResult(false, msg)
    }
}

/** Does one action on the device. The Android implementation lives in engine/Performer.kt; tests use a fake. */
fun interface Performer {
    suspend fun perform(block: Block, snapshot: Snapshot): PerformResult
}

data class RunResult(val lines: List<String>, val stopped: Boolean, val failures: Int)

/**
 * Runs an action list in order: If/Else (conditions read a fresh snapshot with the current variables), Wait,
 * Stop and Set variable are handled here; every other block goes to the [Performer]. A failing action is logged and
 * the run carries on with the next one.
 */
class Runner(
    private val performer: Performer,
    private val snapshot: () -> Snapshot,
    private val vars: MutableMap<String, String>,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val onVarsChanged: (Map<String, String>) -> Unit = {},
) {
    private val lines = mutableListOf<String>()
    private var failures = 0
    private var steps = 0

    private class StopSignal : RuntimeException()

    suspend fun run(actions: List<Step>): RunResult {
        val stopped = try { runList(actions, 0); false } catch (_: StopSignal) { true }
        return RunResult(lines.toList(), stopped, failures)
    }

    private fun snap() = snapshot().copy(vars = vars.toMap())

    private suspend fun runList(list: List<Step>, depth: Int) {
        for (s in list) runStep(s, depth)
    }

    private suspend fun runStep(s: Step, depth: Int) {
        if (++steps > 500) { lines += "✗ stopped: more than 500 steps"; throw StopSignal() }
        val pad = "  ".repeat(depth)
        when (s) {
            is Step.If -> {
                val r = Evaluator.eval(s.cond, snap())
                lines += "${pad}If ${Summary.condition(s.cond) ?: "(always)"} → ${if (r.ok) "yes" else "no"}"
                runList(if (r.ok) s.then else s.otherwise, depth + 1)
            }
            is Step.Do -> {
                val b = s.block
                val sentence = Catalog.sentence(b)
                when (b.type) {
                    "wait" -> {
                        val sec = b.int("seconds", 5).coerceIn(0, 86_400)
                        lines += "$pad⏱ wait ${Fmt.duration(sec)}"
                        sleep(sec * 1000L)
                    }
                    "stop" -> { lines += "$pad■ stop"; throw StopSignal() }
                    "set_var" -> {
                        val name = b.p("name").trim()
                        if (name.isEmpty()) { failures++; lines += "$pad✗ set variable: no name"; return }
                        val value = Interp.apply(b.p("value"), snap())
                        when (b.p("op").ifBlank { "set" }) {
                            "add" -> {
                                val cur = vars[name]?.toDoubleOrNull() ?: 0.0
                                val add = value.toDoubleOrNull() ?: 1.0
                                vars[name] = num(cur + add)
                            }
                            "clear" -> vars.remove(name)
                            else -> vars[name] = value
                        }
                        onVarsChanged(vars.toMap())
                        lines += "$pad✓ $sentence  (${name} = ${vars[name] ?: "∅"})"
                    }
                    else -> {
                        val r = try { performer.perform(b, snap()) } catch (c: CancellationException) { throw c } catch (t: Throwable) {
                            PerformResult.fail(t.message ?: t.javaClass.simpleName)
                        }
                        if (r.ok) {
                            lines += "$pad✓ $sentence" + if (r.message.isNotBlank()) "  (${r.message})" else ""
                            val save = b.p("save").trim()
                            if (save.isNotEmpty() && r.output != null) { vars[save] = r.output; onVarsChanged(vars.toMap()) }
                        } else {
                            failures++
                            lines += "$pad✗ $sentence: ${r.message}"
                        }
                    }
                }
            }
        }
    }

    private fun num(d: Double) = if (d == Math.floor(d) && !d.isInfinite()) d.toLong().toString() else d.toString()
}

// ---------------- Run log ----------------

enum class Outcome { RAN, SKIPPED, FAILED, TEST }

data class LogEntry(
    val ruleId: String,
    val ruleName: String,
    val at: Long,
    val outcome: Outcome,
    /** Why it woke up. */
    val cause: String,
    /** Condition checks and action results, one per line. */
    val lines: List<String>,
)

/** Turns an event into decisions for each rule. Pure: the Android engine supplies the snapshot and runs the actions. */
object Decide {
    data class Decision(val rule: Rule, val trigger: Block, val pass: Boolean, val lines: List<String>)

    fun forEvent(rules: List<Rule>, e: Event, s: Snapshot, onlyRule: String? = null): List<Decision> =
        rules.filter { (it.enabled || onlyRule == it.id) && (onlyRule == null || it.id == onlyRule) }.mapNotNull { r ->
            val t = r.triggers.firstOrNull { Triggers.matches(it, e) } ?: return@mapNotNull null
            val c = Evaluator.eval(r.condition, s)
            Decision(r, t, c.ok, c.lines)
        }
}
