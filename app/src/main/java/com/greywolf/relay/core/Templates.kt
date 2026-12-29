package com.greywolf.relay.core

/** Starter rules. Device names / networks / PINs are left for the user to pick (the editor flags them in amber). */
data class Template(val key: String, val name: String, val blurb: String, val icon: String, val build: () -> Rule)

object Templates {
    private fun b(type: String, vararg kv: Pair<String, String>) = Block(type, mapOf(*kv))
    private fun leaf(type: String, vararg kv: Pair<String, String>) = Cond.Leaf(b(type, *kv))
    private fun act(type: String, vararg kv: Pair<String, String>) = Step.Do(b(type, *kv))

    val all = listOf(
        Template("car", "Car mode", "Car Bluetooth connects → music on, volume up, a heads-up.", "car") {
            Rule(name = "Car mode", icon = "car",
                triggers = listOf(b("bt_connect")),
                actions = listOf(
                    act("media", "cmd" to "play"),
                    act("volume", "stream" to "media", "level" to "80"),
                    act("notify", "title" to "Car mode", "text" to "Drive safe. Music's on."),
                ))
        },
        Template("bedtime", "Bedtime lock", "At 10:30 PM on school nights: Do Not Disturb, dim screen, PIN lock.", "moon") {
            Rule(name = "Bedtime lock", icon = "moon",
                triggers = listOf(b("time", "time" to "22:30", "days" to (0b0001111 or 0b1000000).toString())),
                condition = Cond.Group(true, listOf(leaf("c_charging", "state" to "no"))),
                actions = listOf(
                    act("dnd", "mode" to "alarms"),
                    act("brightness", "mode" to "level", "level" to "10"),
                    act("lock", "message" to "Bedtime. Phone's resting.", "auto" to "0"),
                ))
        },
        Template("headphones", "Headphones → music", "Plug in headphones and your music starts (if nothing's playing).", "headphones") {
            Rule(name = "Headphones → music", icon = "headphones",
                triggers = listOf(b("headphones", "state" to "connected")),
                condition = Cond.Group(true, listOf(leaf("c_media", "state" to "no"))),
                actions = listOf(act("volume", "stream" to "media", "level" to "50"), act("media", "cmd" to "play")))
        },
        Template("battery", "Low battery saver", "Battery hits 20% while unplugged → dim the screen and tell you.", "battery") {
            Rule(name = "Low battery saver", icon = "battery",
                triggers = listOf(b("battery", "dir" to "below", "level" to "20")),
                condition = Cond.Group(true, listOf(leaf("c_charging", "state" to "no"))),
                actions = listOf(
                    act("brightness", "mode" to "level", "level" to "25"),
                    act("notify", "title" to "Battery at {battery}%", "text" to "Dimmed the screen to stretch it."),
                ))
        },
        Template("leaving", "Leaving home Wi-Fi", "Leave your home network → ringer back on, with a reminder.", "home") {
            Rule(name = "Leaving home", icon = "home",
                triggers = listOf(b("wifi_disconnect")),
                actions = listOf(act("ringer", "mode" to "normal"), act("notify", "title" to "Left home", "text" to "Ringer's back on.")))
        },
        Template("watch_battery", "Battery on your wrist", "Phone drops to 15% while unplugged → a double buzz on your watch.", "watch") {
            Rule(name = "Battery on your wrist", icon = "watch",
                triggers = listOf(b("battery", "dir" to "below", "level" to "15")),
                condition = Cond.Group(true, listOf(leaf("c_charging", "state" to "no"))),
                actions = listOf(act("watch_notify", "title" to "Phone at {battery}%", "text" to "Plug it in when you can.", "vibe" to "double",
                    "icon" to "battery", "color" to "amber", "dismiss" to "yes")))
        },
        Template("torch", "Flashlight button", "A home-screen shortcut and tile that toggles the flashlight.", "flashlight") {
            Rule(name = "Flashlight", icon = "flashlight", triggers = listOf(b("manual")), actions = listOf(act("flashlight", "mode" to "toggle")))
        },
    )
}
