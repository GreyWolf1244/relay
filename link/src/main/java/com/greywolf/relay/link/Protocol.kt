package com.greywolf.relay.link

import org.json.JSONArray
import org.json.JSONObject

/** Message paths and capability names on Google's Wearable Data Layer (both apps declare their capability). */
object Paths {
    /** phone → watch: a [WatchNote] to show. */
    const val NOTIFY = "/relay/notify"
    /** watch → phone: run a rule (a "Run rule" button on a watch notification). */
    const val RUN_RULE = "/relay/run_rule"
    /** either way: who I am and which version ([Hello]); the phone answers with its own. */
    const val HELLO = "/relay/hello"
    /** phone → watch: an [ApprovalRequest] ("Unlock phone?"). */
    const val APPROVE_REQ = "/relay/approve_req"
    /** phone → watch: take that prompt down. */
    const val APPROVE_CANCEL = "/relay/approve_cancel"
    /** watch → phone: an [ApprovalReply] (shown / approve / deny). */
    const val APPROVE_REPLY = "/relay/approve_reply"
    /** watch → phone: a [OneUseGrant] (a one-use PIN made on the watch). */
    const val ONE_USE = "/relay/one_use"
    /** phone → watch: a [OneUseAck]. */
    const val ONE_USE_ACK = "/relay/one_use_ack"

    const val CAP_WATCH = "relay_watch"
    const val CAP_PHONE = "relay_phone"

    /** NSD (mDNS) service type for the Wi-Fi link. */
    const val NSD_TYPE = "_relaylink._tcp."
}

/** How the watch buzzes for a notification. Each is its own notification channel on the watch. */
enum class Vibe(val key: String, val label: String, val pattern: LongArray) {
    SHORT("short", "Short", longArrayOf(0, 140)),
    LONG("long", "Long", longArrayOf(0, 650)),
    DOUBLE("double", "Double", longArrayOf(0, 110, 120, 110)),
    NONE("none", "None", longArrayOf());

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: SHORT
    }
}

/** Icons a watch notification can carry (the watch ships a drawable for each). */
object NoteIcons {
    val all = listOf("bell", "bolt", "battery", "car", "home", "moon", "phone", "lock", "music", "clock")
    fun of(key: String?) = if (key in all) key!! else "bell"
}

/** Accent colours a watch notification can carry: key to ARGB. */
object NoteColors {
    val all = linkedMapOf(
        "blue" to 0xFF8AB0FF.toInt(),
        "mint" to 0xFF8FE3B6.toInt(),
        "amber" to 0xFFF0C36A.toInt(),
        "red" to 0xFFFF8F87.toInt(),
        "violet" to 0xFFC3A6FF.toInt(),
        "white" to 0xFFECEEF3.toInt(),
    )
    fun argb(key: String?): Int = all[key] ?: all.getValue("blue")
    fun of(key: String?) = if (key != null && key in all) key else "blue"
}

/** A button on the watch notification: dismiss it, or ask the phone to run a rule. */
data class NoteButton(val kind: String, val label: String, val ruleId: String = "") {
    companion object {
        const val DISMISS = "dismiss"
        const val RUN = "run"
    }
}

/** One notification sent to the watch by a "Notify watch" action. Text is already interpolated on the phone. */
data class WatchNote(
    val id: String,
    val title: String,
    val text: String = "",
    val vibe: Vibe = Vibe.SHORT,
    val icon: String = "bell",
    val color: String = "blue",
    val buttons: List<NoteButton> = emptyList(),
    /** When the phone made it (epoch ms). */
    val at: Long = 0,
    /** The rule that sent it, for the watch's list. */
    val ruleName: String = "",
)

/** Who's on the other end. Sent when an app starts and answered by the other side. */
data class Hello(
    val role: String,
    val name: String,
    val versionCode: Long,
    val versionName: String,
    /** Wi-Fi pairing id this side holds ("" when not paired over Wi-Fi). */
    val pairId: String = "",
) {
    companion object {
        const val PHONE = "phone"
        const val WATCH = "watch"
    }
}

/** A watch asking the phone to run one of its rules. */
data class RunRule(val ruleId: String, val noteId: String = "", val source: String = "Watch button")

/** JSON codecs (org.json, the same as the phone app's rules), tolerant of missing fields so versions can differ. */
object LinkJson {
    fun note(n: WatchNote): JSONObject = JSONObject()
        .put("id", n.id).put("title", n.title).put("text", n.text).put("vibe", n.vibe.key)
        .put("icon", n.icon).put("color", n.color).put("at", n.at).put("rule", n.ruleName)
        .put("buttons", JSONArray().apply { n.buttons.forEach { put(JSONObject().put("k", it.kind).put("l", it.label).put("r", it.ruleId)) } })

    fun note(o: JSONObject): WatchNote {
        val b = o.optJSONArray("buttons") ?: JSONArray()
        return WatchNote(
            id = o.optString("id").ifBlank { "n" + o.optLong("at") },
            title = o.optString("title").ifBlank { "Relay" }.take(120),
            text = o.optString("text").take(1000),
            vibe = Vibe.of(o.optString("vibe")),
            icon = NoteIcons.of(o.optString("icon")),
            color = NoteColors.of(o.optString("color")),
            buttons = (0 until b.length()).mapNotNull { i ->
                val x = b.optJSONObject(i) ?: return@mapNotNull null
                val k = x.optString("k")
                if (k != NoteButton.DISMISS && k != NoteButton.RUN) null else NoteButton(k, x.optString("l").ifBlank { if (k == NoteButton.RUN) "Run" else "Dismiss" }.take(24), x.optString("r"))
            }.take(3),
            at = o.optLong("at"),
            ruleName = o.optString("rule"),
        )
    }

    fun hello(h: Hello): JSONObject = JSONObject().put("role", h.role).put("name", h.name).put("vc", h.versionCode).put("vn", h.versionName).put("pair", h.pairId)
    fun hello(o: JSONObject) = Hello(o.optString("role"), o.optString("name"), o.optLong("vc"), o.optString("vn"), o.optString("pair"))

    fun run(r: RunRule): JSONObject = JSONObject().put("rule", r.ruleId).put("note", r.noteId).put("src", r.source)
    fun run(o: JSONObject) = RunRule(o.optString("rule"), o.optString("note"), o.optString("src").ifBlank { "Watch button" })

    fun notes(l: List<WatchNote>): String = JSONArray().apply { l.forEach { put(note(it)) } }.toString()
    fun notes(s: String): List<WatchNote> = if (s.isBlank()) emptyList() else runCatching {
        val a = JSONArray(s); (0 until a.length()).map { note(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun bytes(o: JSONObject): ByteArray = o.toString().toByteArray(Charsets.UTF_8)
    fun obj(b: ByteArray): JSONObject = JSONObject(String(b, Charsets.UTF_8))
}

/** How a message reached (or will reach) the other side. Shown on both apps and written to the Activity log. */
enum class Via(val label: String) {
    BLUETOOTH("Bluetooth"),
    CLOUD("Wi-Fi / cloud (through Google)"),
    WIFI("Wi-Fi (direct)"),
    NONE("not connected");
}
