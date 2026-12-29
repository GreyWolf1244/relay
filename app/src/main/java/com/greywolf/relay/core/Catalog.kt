package com.greywolf.relay.core

enum class Kind { TRIGGER, CONDITION, ACTION }

/** Picker categories (also pick the block's icon tile). */
enum class Cat(val label: String, val icon: String) {
    CONNECTIONS("Connections", "bluetooth"),
    POWER("Power", "battery"),
    TIME("Time", "clock"),
    DEVICE("Device", "phone"),
    APPS("Apps", "apps"),
    MEDIA("Media & sound", "music"),
    ALERTS("Alerts", "bell"),
    SCREEN("Screen & lock", "lock"),
    WEB("Web", "globe"),
    LOGIC("Logic & variables", "branch"),
    WATCH("Watch", "watch"),
}

/** What a block needs from Android. Checked and granted in the Permissions center (engine/Perms.kt). */
enum class Perm {
    NOTIFICATIONS, BLUETOOTH, LOCATION, BACKGROUND_LOCATION, OVERLAY, DND_ACCESS, WRITE_SETTINGS,
    NOTIFICATION_ACCESS, ACCESSIBILITY, EXACT_ALARMS, BATTERY,
}

sealed interface PKind {
    data object Text : PKind
    data object LongText : PKind
    data class Number(val min: Int, val max: Int, val suffix: String = "") : PKind
    data class Slider(val min: Int, val max: Int, val suffix: String = "%", val step: Int = 1) : PKind
    data class Choice(val options: List<Pair<String, String>>) : PKind
    data object Time : PKind
    data object Days : PKind
    /** Paired Bluetooth device; stores the address in the key and the name in "<key>Name". */
    data object BtDevice : PKind
    data object Ssid : PKind
    /** Installed app; stores the package in the key and the label in "<key>Name". */
    data object App : PKind
    /** A PIN typed by the user; only a salted hash is stored. */
    data object Pin : PKind
    data object Variable : PKind
    /** Another rule; stores its id in the key and its name in "<key>Name". */
    data object RuleRef : PKind
    /** One of the watch notification icons (link/NoteIcons). */
    data object IconPick : PKind
    /** One of the watch notification colors (link/NoteColors). */
    data object ColorPick : PKind
}

data class Param(val key: String, val label: String, val kind: PKind, val default: String = "", val hint: String = "", val optional: Boolean = false)

data class BlockDef(
    val type: String,
    val kind: Kind,
    val cat: Cat,
    val title: String,
    val description: String,
    val params: List<Param> = emptyList(),
    val perms: Set<Perm> = emptySet(),
    /** Honest note shown on the block when Android limits what it can do. */
    val limitation: String? = null,
    val icon: String = cat.icon,
    val sentence: (Block) -> String,
) {
    fun create(): Block = Block(type, params.filter { it.default.isNotEmpty() }.associate { it.key to it.default })
}

private fun choice(vararg o: Pair<String, String>) = PKind.Choice(o.toList())
private fun Block.name(key: String, fallback: String) = p("${key}Name").ifBlank { p(key).ifBlank { fallback } }
private fun quoted(s: String) = "“$s”"

object Catalog {
    // ---------------- Triggers ----------------
    private val triggers = listOf(
        BlockDef("bt_connect", Kind.TRIGGER, Cat.CONNECTIONS, "Bluetooth connects", "A paired device connects (car, buds, speaker).",
            listOf(Param("device", "Device", PKind.BtDevice, hint = "Any device", optional = true)), setOf(Perm.BLUETOOTH), icon = "bluetooth") {
            "Bluetooth connects to ${it.name("device", "any device")}"
        },
        BlockDef("bt_disconnect", Kind.TRIGGER, Cat.CONNECTIONS, "Bluetooth disconnects", "A paired device disconnects.",
            listOf(Param("device", "Device", PKind.BtDevice, hint = "Any device", optional = true)), setOf(Perm.BLUETOOTH), icon = "bluetooth") {
            "${it.name("device", "a Bluetooth device")} disconnects"
        },
        BlockDef("wifi_connect", Kind.TRIGGER, Cat.CONNECTIONS, "Wi-Fi connects", "Joins a Wi-Fi network (leave the name empty for any).",
            listOf(Param("ssid", "Network name", PKind.Ssid, hint = "Any network", optional = true)), setOf(Perm.LOCATION, Perm.BACKGROUND_LOCATION), icon = "wifi") {
            "Wi-Fi connects to ${it.p("ssid").ifBlank { "any network" }}"
        },
        BlockDef("wifi_disconnect", Kind.TRIGGER, Cat.CONNECTIONS, "Wi-Fi disconnects", "Leaves a Wi-Fi network, like walking out of home.",
            listOf(Param("ssid", "Network name", PKind.Ssid, hint = "Any network", optional = true)), setOf(Perm.LOCATION, Perm.BACKGROUND_LOCATION), icon = "wifi") {
            "Wi-Fi disconnects from ${it.p("ssid").ifBlank { "any network" }}"
        },
        BlockDef("wifi_state", Kind.TRIGGER, Cat.CONNECTIONS, "Wi-Fi turned on or off", "The Wi-Fi switch changes.",
            listOf(Param("state", "When Wi-Fi is turned", choice("on" to "On", "off" to "Off"), "off")), icon = "wifi") {
            "Wi-Fi is turned ${it.p("state").ifBlank { "off" }}"
        },
        BlockDef("power", Kind.TRIGGER, Cat.POWER, "Charger plugged or unplugged", "Power connects or disconnects.",
            listOf(Param("state", "When the charger is", choice("plugged" to "Plugged in", "unplugged" to "Unplugged"), "plugged")), icon = "bolt") {
            if (it.p("state") == "unplugged") "charger is unplugged" else "charger is plugged in"
        },
        BlockDef("battery", Kind.TRIGGER, Cat.POWER, "Battery level crosses", "Battery drops below or rises above a level.",
            listOf(
                Param("dir", "Direction", choice("below" to "Drops to", "above" to "Rises to"), "below"),
                Param("level", "Level", PKind.Slider(1, 100), "20"),
            ), icon = "battery") {
            if (it.p("dir") == "above") "battery rises to ${it.int("level", 80)}%" else "battery drops to ${it.int("level", 20)}%"
        },
        BlockDef("time", Kind.TRIGGER, Cat.TIME, "Time of day", "At a set time on chosen days.",
            listOf(Param("time", "Time", PKind.Time, "22:30"), Param("days", "Days", PKind.Days, Days.ALL.toString())),
            setOf(Perm.EXACT_ALARMS), icon = "clock") {
            "it's ${Clock.label(Clock.parse(it.p("time"), 1350))}, ${Days.label(it.int("days", Days.ALL))}"
        },
        BlockDef("headphones", Kind.TRIGGER, Cat.MEDIA, "Headphones", "Wired, USB or Bluetooth headphones connect or disconnect.",
            listOf(Param("state", "When headphones", choice("connected" to "Connect", "disconnected" to "Disconnect"), "connected")), icon = "headphones") {
            if (it.p("state") == "disconnected") "headphones disconnect" else "headphones connect"
        },
        BlockDef("screen", Kind.TRIGGER, Cat.DEVICE, "Screen on, off or unlocked", "The screen turns on or off, or you unlock the phone.",
            listOf(Param("state", "When the screen", choice("on" to "Turns on", "off" to "Turns off", "unlocked" to "Is unlocked"), "unlocked")), icon = "phone") {
            when (it.p("state")) { "on" -> "screen turns on"; "off" -> "screen turns off"; else -> "phone is unlocked" }
        },
        BlockDef("app", Kind.TRIGGER, Cat.APPS, "App opened or closed", "You open or leave an app.",
            listOf(Param("pkg", "App", PKind.App), Param("event", "When it's", choice("opened" to "Opened", "closed" to "Closed"), "opened")),
            setOf(Perm.ACCESSIBILITY), icon = "apps") {
            "${it.name("pkg", "an app")} is ${it.p("event").ifBlank { "opened" }}"
        },
        BlockDef("notification", Kind.TRIGGER, Cat.APPS, "Notification received", "An app posts a notification, optionally containing some text.",
            listOf(Param("pkg", "From app", PKind.App, hint = "Any app", optional = true), Param("contains", "Containing text", PKind.Text, hint = "Anything", optional = true)),
            setOf(Perm.NOTIFICATION_ACCESS), icon = "bell") {
            val c = it.p("contains")
            "${it.name("pkg", "any app")} notifies" + if (c.isNotBlank()) " with ${quoted(c)}" else ""
        },
        BlockDef("boot", Kind.TRIGGER, Cat.DEVICE, "Phone starts up", "After the phone restarts.", icon = "power") { "the phone starts up" },
        BlockDef("manual", Kind.TRIGGER, Cat.LOGIC, "Shortcut or tile", "Run it yourself: a home-screen shortcut, the Relay quick-settings tile, or Test run.",
            icon = "play") { "you tap its shortcut or tile" },
    )

    // ---------------- Conditions ----------------
    private val conditions = listOf(
        BlockDef("c_bt", Kind.CONDITION, Cat.CONNECTIONS, "Bluetooth device connected", "A paired device is connected right now.",
            listOf(Param("device", "Device", PKind.BtDevice, hint = "Any device", optional = true)), setOf(Perm.BLUETOOTH), icon = "bluetooth") {
            "connected to ${it.name("device", "a Bluetooth device")}"
        },
        BlockDef("c_wifi_state", Kind.CONDITION, Cat.CONNECTIONS, "Wi-Fi on or off", "Whether the Wi-Fi switch is on.",
            listOf(Param("state", "Wi-Fi is", choice("on" to "On", "off" to "Off"), "off")), icon = "wifi") {
            "Wi-Fi is ${it.p("state").ifBlank { "off" }}"
        },
        BlockDef("c_ssid", Kind.CONDITION, Cat.CONNECTIONS, "Connected to Wi-Fi network", "On a specific network (or any).",
            listOf(Param("ssid", "Network name", PKind.Ssid, hint = "Any network", optional = true)), setOf(Perm.LOCATION, Perm.BACKGROUND_LOCATION), icon = "wifi") {
            "on Wi-Fi ${it.p("ssid").ifBlank { "(any network)" }}"
        },
        BlockDef("c_charging", Kind.CONDITION, Cat.POWER, "Charging", "Plugged into power.",
            listOf(Param("state", "Phone is", choice("yes" to "Charging", "no" to "Not charging"), "yes")), icon = "bolt") {
            if (it.p("state") == "no") "not charging" else "charging"
        },
        BlockDef("c_battery", Kind.CONDITION, Cat.POWER, "Battery between", "Battery level is inside a range.",
            listOf(Param("min", "From", PKind.Slider(0, 100), "0"), Param("max", "To", PKind.Slider(0, 100), "30")), icon = "battery") {
            "battery is ${it.int("min")}–${it.int("max", 100)}%"
        },
        BlockDef("c_time", Kind.CONDITION, Cat.TIME, "Time between", "Now is inside a time window (can cross midnight).",
            listOf(Param("from", "From", PKind.Time, "22:00"), Param("to", "Until", PKind.Time, "07:00"), Param("days", "Days", PKind.Days, Days.ALL.toString())), icon = "clock") {
            "between ${Clock.label(Clock.parse(it.p("from"), 1320))} and ${Clock.label(Clock.parse(it.p("to"), 420))}" +
                it.int("days", Days.ALL).let { d -> if (d == Days.ALL || d == 0) "" else ", ${Days.label(d)}" }
        },
        BlockDef("c_headphones", Kind.CONDITION, Cat.MEDIA, "Headphones connected", "Wired, USB or Bluetooth audio is connected.",
            listOf(Param("state", "Headphones are", choice("yes" to "Connected", "no" to "Not connected"), "yes")), icon = "headphones") {
            if (it.p("state") == "no") "no headphones" else "headphones are in"
        },
        BlockDef("c_ringer", Kind.CONDITION, Cat.MEDIA, "Ringer mode", "Sound, vibrate or silent.",
            listOf(Param("mode", "Ringer is", choice("normal" to "Sound", "vibrate" to "Vibrate", "silent" to "Silent"), "normal")), icon = "volume") {
            "ringer is ${mapOf("normal" to "on sound", "vibrate" to "on vibrate", "silent" to "silent")[it.p("mode")] ?: "on sound"}"
        },
        BlockDef("c_screen", Kind.CONDITION, Cat.DEVICE, "Screen on or off", "Whether the screen is on.",
            listOf(Param("state", "Screen is", choice("on" to "On", "off" to "Off"), "on")), icon = "phone") {
            "screen is ${it.p("state").ifBlank { "on" }}"
        },
        BlockDef("c_media", Kind.CONDITION, Cat.MEDIA, "Media playing", "Music or video is playing.",
            listOf(Param("state", "Media is", choice("yes" to "Playing", "no" to "Not playing"), "yes")), icon = "music") {
            if (it.p("state") == "no") "nothing is playing" else "media is playing"
        },
        BlockDef("c_var", Kind.CONDITION, Cat.LOGIC, "Variable compare", "Compare a Relay variable with a value.",
            listOf(
                Param("name", "Variable", PKind.Variable, "count"),
                Param("op", "Is", choice("eq" to "=", "ne" to "≠", "gt" to ">", "lt" to "<", "has" to "contains"), "eq"),
                Param("value", "Value", PKind.Text, optional = true),
            ), icon = "variable") {
            val op = mapOf("eq" to "=", "ne" to "≠", "gt" to ">", "lt" to "<", "has" to "contains")[it.p("op")] ?: "="
            "${it.p("name").ifBlank { "variable" }} $op ${it.p("value").ifBlank { "\"\"" }}"
        },
    )

    // ---------------- Actions ----------------
    private val actions = listOf(
        BlockDef("notify", Kind.ACTION, Cat.ALERTS, "Send notification", "Post a notification with your own title and text. {battery}, {time} and {variables} work.",
            listOf(Param("title", "Title", PKind.Text, "Relay"), Param("text", "Text", PKind.LongText, optional = true)), setOf(Perm.NOTIFICATIONS), icon = "bell") {
            "notify ${quoted(it.p("title").ifBlank { "Relay" })}"
        },
        BlockDef("flashlight", Kind.ACTION, Cat.DEVICE, "Flashlight", "Turn the flashlight on, off or toggle it.",
            listOf(Param("mode", "Flashlight", choice("on" to "On", "off" to "Off", "toggle" to "Toggle"), "toggle")), icon = "flashlight") {
            when (it.p("mode")) { "on" -> "flashlight on"; "off" -> "flashlight off"; else -> "toggle flashlight" }
        },
        BlockDef("media", Kind.ACTION, Cat.MEDIA, "Media control", "Play, pause or skip whatever app is playing (like a headset button).",
            listOf(Param("cmd", "Command", choice("play" to "Play", "pause" to "Pause", "toggle" to "Play/Pause", "next" to "Next", "previous" to "Previous"), "play")), icon = "music") {
            mapOf("play" to "play music", "pause" to "pause music", "toggle" to "play/pause music", "next" to "next track", "previous" to "previous track")[it.p("cmd")] ?: "play music"
        },
        BlockDef("volume", Kind.ACTION, Cat.MEDIA, "Set volume", "Set a volume stream to a level.",
            listOf(
                Param("stream", "Stream", choice("media" to "Media", "ring" to "Ring", "notification" to "Notification", "alarm" to "Alarm"), "media"),
                Param("level", "Level", PKind.Slider(0, 100), "60"),
            ), icon = "volume") {
            "${it.p("stream").ifBlank { "media" }} volume ${it.int("level", 60)}%"
        },
        BlockDef("ringer", Kind.ACTION, Cat.MEDIA, "Ringer mode", "Sound, vibrate or silent.",
            listOf(Param("mode", "Ringer", choice("normal" to "Sound", "vibrate" to "Vibrate", "silent" to "Silent"), "vibrate")), setOf(Perm.DND_ACCESS), icon = "volume") {
            "ringer ${mapOf("normal" to "on", "vibrate" to "to vibrate", "silent" to "silent")[it.p("mode")] ?: "to vibrate"}"
        },
        BlockDef("dnd", Kind.ACTION, Cat.ALERTS, "Do Not Disturb", "Turn Do Not Disturb on (priority, alarms only, total silence) or off.",
            listOf(Param("mode", "Do Not Disturb", choice("off" to "Off", "priority" to "Priority only", "alarms" to "Alarms only", "none" to "Total silence"), "alarms")),
            setOf(Perm.DND_ACCESS), icon = "moon") {
            if (it.p("mode") == "off") "Do Not Disturb off" else "Do Not Disturb (${mapOf("priority" to "priority", "alarms" to "alarms only", "none" to "silence")[it.p("mode")] ?: "alarms only"})"
        },
        BlockDef("lock", Kind.ACTION, Cat.SCREEN, "Lock screen with PIN", "Cover the phone with your own lock screen until your PIN is entered, or approve it on your watch. Emergency calls always work.",
            listOf(
                Param("pin", "PIN", PKind.Pin),
                Param("pinLen", "PIN length", PKind.Number(4, 8), "4", optional = true),
                Param("message", "Message", PKind.Text, "Phone's resting.", optional = true),
                Param("auto", "Unlock by itself after", PKind.Number(0, 720, "min"), "0", hint = "0 = only with the PIN"),
                Param("unlock", "Unlock with", choice("pin" to "PIN only", "watch" to "Approve on watch", "both" to "Watch and PIN"), "pin", optional = true),
            ), setOf(Perm.OVERLAY), icon = "lock",
            limitation = "Covers every app and comes back after a restart, but not the notification shade. Starting the phone in Safe mode turns it off: your way out if you forget the PIN.") {
            when (UnlockMethod.of(it.p("unlock"))) {
                UnlockMethod.PIN -> "lock with PIN"
                UnlockMethod.WATCH -> "lock (approve on watch, or PIN)"
                UnlockMethod.BOTH -> "lock (watch and PIN)"
            }
        },
        BlockDef("launch", Kind.ACTION, Cat.APPS, "Open app", "Launch an app.",
            listOf(Param("pkg", "App", PKind.App)), setOf(Perm.OVERLAY), icon = "apps",
            limitation = "Android only lets apps open other apps from the background with “Display over other apps”.") {
            "open ${it.name("pkg", "an app")}"
        },
        BlockDef("url", Kind.ACTION, Cat.WEB, "Open link", "Open a web page or deep link.",
            listOf(Param("url", "Link", PKind.Text, "https://")), setOf(Perm.OVERLAY), icon = "globe") {
            "open ${it.p("url").removePrefix("https://").removePrefix("http://").ifBlank { "a link" }.take(28)}"
        },
        BlockDef("vibrate", Kind.ACTION, Cat.ALERTS, "Vibrate", "A short buzz, a long one, or a double tap.",
            listOf(Param("pattern", "Pattern", choice("short" to "Short", "long" to "Long", "double" to "Double"), "short")), icon = "vibrate") {
            "vibrate (${it.p("pattern").ifBlank { "short" }})"
        },
        BlockDef("toast", Kind.ACTION, Cat.ALERTS, "Show toast", "A small message at the bottom of the screen.",
            listOf(Param("text", "Text", PKind.Text, "Done")), icon = "toast") {
            "toast ${quoted(it.p("text").ifBlank { "Done" })}"
        },
        BlockDef("speak", Kind.ACTION, Cat.MEDIA, "Speak text", "Read text aloud with the phone's text-to-speech.",
            listOf(Param("text", "Text", PKind.LongText, "Battery at {battery} percent")), icon = "speak") {
            "say ${quoted(it.p("text").take(30))}"
        },
        BlockDef("brightness", Kind.ACTION, Cat.SCREEN, "Screen brightness", "Set brightness, or hand it back to auto.",
            listOf(Param("mode", "Mode", choice("level" to "Set level", "auto" to "Auto"), "level"), Param("level", "Level", PKind.Slider(1, 100), "30")),
            setOf(Perm.WRITE_SETTINGS), icon = "sun") {
            if (it.p("mode") == "auto") "auto brightness" else "brightness ${it.int("level", 30)}%"
        },
        BlockDef("wifi_toggle", Kind.ACTION, Cat.CONNECTIONS, "Wi-Fi on/off", "Opens the Wi-Fi panel so you can flip it with one tap.", icon = "wifi",
            limitation = "Since Android 10, apps can't switch Wi-Fi themselves without root. Relay opens the Wi-Fi panel instead.") {
            "open Wi-Fi switch"
        },
        BlockDef("bt_toggle", Kind.ACTION, Cat.CONNECTIONS, "Bluetooth on/off", "Opens Bluetooth settings so you can flip it.", icon = "bluetooth",
            limitation = "Android doesn't let apps switch Bluetooth themselves without root (apps for Android 13+). Relay opens Bluetooth settings instead.") {
            "open Bluetooth settings"
        },
        BlockDef("http", Kind.ACTION, Cat.WEB, "HTTP request", "Call a URL (webhooks, IFTTT, Home Assistant). Optionally save the reply to a variable.",
            listOf(
                Param("method", "Method", choice("GET" to "GET", "POST" to "POST"), "GET"),
                Param("url", "URL", PKind.Text, "https://"),
                Param("body", "Body (POST)", PKind.LongText, optional = true),
                Param("save", "Save reply to variable", PKind.Variable, optional = true),
            ), icon = "code") {
            "${it.p("method").ifBlank { "GET" }} ${it.p("url").removePrefix("https://").removePrefix("http://").ifBlank { "a URL" }.take(24)}"
        },
        BlockDef("set_var", Kind.ACTION, Cat.LOGIC, "Set variable", "Store a value (text or number) to use in conditions and messages as {name}.",
            listOf(
                Param("name", "Variable", PKind.Variable, "count"),
                Param("op", "Do", choice("set" to "Set to", "add" to "Add", "clear" to "Clear"), "set"),
                Param("value", "Value", PKind.Text, optional = true),
            ), icon = "variable") {
            when (it.p("op")) {
                "add" -> "add ${it.p("value").ifBlank { "1" }} to ${it.p("name")}"
                "clear" -> "clear ${it.p("name")}"
                else -> "set ${it.p("name").ifBlank { "variable" }} = ${it.p("value").ifBlank { "\"\"" }}"
            }
        },
        BlockDef("wait", Kind.ACTION, Cat.LOGIC, "Wait", "Pause before the next action.",
            listOf(Param("seconds", "Seconds", PKind.Number(1, 86_400, "s"), "5")), icon = "hourglass") {
            "wait ${Fmt.duration(it.int("seconds", 5))}"
        },
        BlockDef("stop", Kind.ACTION, Cat.LOGIC, "Stop", "End this run here (skip the remaining actions).", icon = "stop") { "stop" },
        BlockDef("watch_notify", Kind.ACTION, Cat.WATCH, "Notify watch", "Buzz your watch with your own title and text. {battery}, {time} and {variables} work.",
            listOf(
                Param("title", "Title", PKind.Text, "Relay"),
                Param("text", "Text", PKind.LongText, optional = true),
                Param("vibe", "Vibration", choice("short" to "Short", "long" to "Long", "double" to "Double", "none" to "None"), "short"),
                Param("icon", "Icon", PKind.IconPick, "bell"),
                Param("color", "Color", PKind.ColorPick, "blue"),
                Param("dismiss", "Dismiss button", choice("yes" to "Show", "no" to "Hide"), "yes"),
                Param("run", "“Run rule” button", PKind.RuleRef, hint = "No button", optional = true),
                Param("runLabel", "Button label", PKind.Text, hint = "Empty = the rule's name", optional = true),
            ), icon = "watch",
            limitation = null) {
            "notify watch ${quoted(it.p("title").ifBlank { "Relay" })}" + if (it.p("run").isNotBlank()) " + ${it.name("run", "a rule")} button" else ""
        },
    )

    /** The structural If / Else step, shown in the action picker. Not a real block type. */
    const val IF_ELSE = "if_else"

    val all: List<BlockDef> = triggers + conditions + actions
    val byType: Map<String, BlockDef> = all.associateBy { it.type }

    fun of(kind: Kind): List<BlockDef> = all.filter { it.kind == kind }

    fun sentence(b: Block): String = b.def?.sentence?.invoke(b) ?: b.type

    fun perms(b: Block): Set<Perm> = b.def?.perms ?: emptySet()

    /** Search the picker: title, description and category, case-insensitive. */
    fun search(kind: Kind, query: String): List<BlockDef> {
        val q = query.trim().lowercase()
        val list = of(kind)
        if (q.isEmpty()) return list
        return list.filter { d -> listOf(d.title, d.description, d.cat.label).any { it.lowercase().contains(q) } }
    }

    /** Required params that are still empty (shown as an amber "Pick a device" hint). */
    fun missing(b: Block): List<Param> {
        val d = b.def ?: return emptyList()
        return d.params.filter { !it.optional && it.kind != PKind.Days && b.p(it.key).isBlank() }
    }
}

object Fmt {
    fun duration(sec: Int): String = when {
        sec < 60 -> "${sec}s"
        sec % 3600 == 0 -> "${sec / 3600}h"
        sec < 3600 && sec % 60 == 0 -> "${sec / 60} min"
        sec < 3600 -> "${sec / 60}m ${sec % 60}s"
        else -> "${sec / 3600}h ${(sec % 3600) / 60}m"
    }

    fun ago(nowMs: Long, thenMs: Long): String {
        if (thenMs <= 0) return "never"
        val s = (nowMs - thenMs) / 1000
        return when {
            s < 45 -> "just now"
            s < 3600 -> "${(s + 30) / 60} min ago"
            s < 86_400 -> "${s / 3600} h ago"
            else -> "${s / 86_400} d ago"
        }
    }
}

/** One line for a whole rule: "When Bluetooth connects to Galaxy Buds · if Wi-Fi is off · then play music, notify". */
object Summary {
    fun triggers(r: Rule): String = if (r.triggers.isEmpty()) "No trigger yet" else
        "When " + r.triggers.joinToString(" or ") { Catalog.sentence(it) }

    fun condition(g: Cond.Group): String? {
        if (g.children.isEmpty()) return null
        return cond(g, top = true)
    }

    private fun cond(c: Cond, top: Boolean = false): String = when (c) {
        is Cond.Leaf -> (if (c.negate) "not " else "") + Catalog.sentence(c.block)
        is Cond.Group -> {
            val inner = c.children.joinToString(if (c.all) " and " else " or ") { cond(it) }
            val wrapped = if (top || c.children.size == 1) inner else "($inner)"
            if (c.negate) "not ($inner)" else wrapped
        }
    }

    fun actions(steps: List<Step>): String = if (steps.isEmpty()) "nothing yet" else steps.joinToString(", ") { step(it) }

    private fun step(s: Step): String = when (s) {
        is Step.Do -> Catalog.sentence(s.block)
        is Step.If -> "if ${condition(s.cond) ?: "…"} then ${actions(s.then)}" + if (s.otherwise.isNotEmpty()) " else ${actions(s.otherwise)}" else ""
    }

    fun rule(r: Rule): String = buildString {
        append(triggers(r))
        condition(r.condition)?.let { append(" · if ").append(it) }
        append(" · then ").append(actions(r.actions))
    }
}
