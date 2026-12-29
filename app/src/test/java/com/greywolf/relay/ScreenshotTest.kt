package com.greywolf.relay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.greywolf.relay.core.*
import com.greywolf.relay.ui.components.BottomNav
import com.greywolf.relay.ui.screens.*
import com.greywolf.relay.ui.theme.C
import com.greywolf.relay.ui.theme.RelayTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalTime

/** Key screens with demo data, rendered to PNGs under app/build/screenshots (CI publishes them to ci-out). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "w392dp-h850dp-xhdpi")
class ScreenshotTest {
    @get:Rule val rule = createComposeRule()
    private var fontScale = 1.0f
    private val now = 1_767_000_000_000L
    private val M = 60_000L

    private fun shot(name: String, content: @Composable () -> Unit) {
        val fs = fontScale
        rule.setContent {
            RelayTheme(reduceMotion = true) {
                val d = androidx.compose.ui.platform.LocalDensity.current
                androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, fs)) {
                    Box(Modifier.fillMaxSize().background(C.Bg)) { content() }
                }
            }
        }
        rule.mainClock.advanceTimeBy(2000)
        rule.onRoot().captureRoboImage("build/screenshots/${if (fs != 1.0f) "${name}_fs$fs" else name}.png")
    }

    private fun b(type: String, vararg kv: Pair<String, String>) = Block(type, mapOf(*kv))

    private val carMode = Rule(id = "car", name = "Car mode", icon = "car",
        triggers = listOf(b("bt_connect", "device" to "11:22:33:44:55:66", "deviceName" to "Camry Audio")),
        condition = Cond.Group(true, listOf(
            Cond.Leaf(b("c_wifi_state", "state" to "off")),
            Cond.Group(false, listOf(Cond.Leaf(b("c_time", "from" to "06:00", "to" to "22:00", "days" to Days.ALL.toString())), Cond.Leaf(b("c_charging", "state" to "yes")))),
        )),
        actions = listOf(
            Step.Do(b("media", "cmd" to "play")),
            Step.Do(b("volume", "stream" to "media", "level" to "80")),
            Step.If(Cond.Group(true, listOf(Cond.Leaf(b("c_battery", "min" to "0", "max" to "30")))),
                then = listOf(Step.Do(b("notify", "title" to "Plug in your phone", "text" to "Battery at {battery}%"))),
                otherwise = listOf(Step.Do(b("notify", "title" to "Car mode", "text" to "Drive safe.")))),
        ), lastRunAt = now - 14 * M)

    private val rows = listOf(
        RuleRow(carMode, emptyList()),
        RuleRow(Templates.all.first { it.key == "bedtime" }.build().copy(id = "bed",
            actions = listOf(Step.Do(b("dnd", "mode" to "alarms")), Step.Do(b("brightness", "mode" to "level", "level" to "10")),
                Step.Do(b("lock", "pin" to PinHash.hash("1234"), "message" to "Bedtime. Phone's resting.")))), listOf(Perm.OVERLAY)),
        RuleRow(Templates.all.first { it.key == "headphones" }.build().copy(id = "hp", lastRunAt = now - 3 * 3600_000L), emptyList()),
        RuleRow(Templates.all.first { it.key == "battery" }.build().copy(id = "bat", enabled = false), emptyList()),
        RuleRow(Templates.all.first { it.key == "leaving" }.build().copy(id = "home",
            triggers = listOf(b("wifi_disconnect", "ssid" to "Drew Home"))), listOf(Perm.LOCATION, Perm.BACKGROUND_LOCATION)),
    )

    @Test fun rules() = shot("01_rules") {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) { RulesScreen(rows, true, 0, now, { _, _ -> }, {}, {}, {}) }
            BottomNav(Tabs, 0) {}
        }
    }

    @Test fun editor() = shot("02_rule_editor") { EditorScreen(carMode, emptyList(), EditorCallbacks()) }

    /** The whole editor on one tall canvas (triggers, nested condition groups, If / Else). */
    @Config(qualifiers = "w392dp-h1750dp-xhdpi")
    @Test fun editorFull() = shot("03_rule_editor_full") { EditorScreen(carMode, emptyList(), EditorCallbacks()) }

    @Test fun picker() = shot("04_block_picker") {
        Box(Modifier.fillMaxSize()) {
            EditorScreen(carMode, emptyList(), EditorCallbacks())
            Box(Modifier.fillMaxSize().background(C.Bg.copy(alpha = 0.7f)))
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.9f)
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(C.Surface).padding(top = 22.dp)) {
                BlockPicker(Kind.ACTION, mapOf(Perm.DND_ACCESS to false, Perm.WRITE_SETTINGS to false), {})
            }
        }
    }

    @Test fun blockEditor() = shot("05_block_settings") {
        Box(Modifier.fillMaxSize()) {
            EditorScreen(carMode, emptyList(), EditorCallbacks())
            Box(Modifier.fillMaxSize().background(C.Bg.copy(alpha = 0.7f)))
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(C.Surface).padding(top = 22.dp)) {
                BlockEditor(b("lock", "message" to "Bedtime. Phone's resting.", "auto" to "0"), PickLists(), {}, {})
            }
        }
    }

    @Test fun lock() = shot("06_lock_screen") {
        LockScreen("Bedtime. Phone's resting.", 0, { "Wrong PIN" }, {}, clock = { LocalTime.of(22, 31) }, initialDigits = "12", live = false)
    }

    @Test fun wizard() = shot("07_permissions_wizard") {
        PermissionWizard(1, mapOf(Perm.NOTIFICATIONS to true, Perm.BATTERY to true, Perm.BLUETOOTH to true, Perm.LOCATION to false, Perm.BACKGROUND_LOCATION to false),
            mapOf(Perm.LOCATION to 1, Perm.BACKGROUND_LOCATION to 1, Perm.BLUETOOTH to 1), {}, {}, {}, {})
    }

    @Test fun batteryGuide() = shot("08_keep_running") {
        PermissionWizard(WizardPages - 1, mapOf(Perm.BATTERY to false), emptyMap(), {}, {}, {}, {})
    }

    @Test fun updates() = shot("09_updates") { UpdatesScreen {} }

    @Test fun activity() = shot("10_activity") {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                ActivityScreen(listOf(
                    LogEntry("car", "Car mode", now - 14 * M, Outcome.RAN, "Camry Audio connected",
                        listOf("✓ Wi-Fi is off", "ANY of:", "  ✓ between 6:00 AM and 10:00 PM", "  ✗ charging", "—", "✓ play music", "✓ media volume 80%  (12/15)",
                            "If battery is 0–30% → no", "  ✓ notify “Car mode”")),
                    LogEntry("home", "Leaving home", now - 52 * M, Outcome.SKIPPED, "left Wi-Fi Drew Home", listOf("✗ not charging")),
                    LogEntry("hp", "Headphones → music", now - 3 * 3600_000L, Outcome.RAN, "headphones connected", listOf("✓ nothing is playing", "—", "✓ media volume 50%", "✓ play music")),
                    LogEntry("bed", "Bedtime lock", now - 20 * 3600_000L, Outcome.FAILED, "scheduled time", listOf("✓ not charging", "—", "✗ lock with PIN: needs “Display over other apps”")),
                    LogEntry("torch", "Flashlight", now - 26 * 3600_000L, Outcome.TEST, "Test run", listOf("✓ toggle flashlight  (on)")),
                ), now, {})
            }
            BottomNav(Tabs, 1) {}
        }
    }

    @Test fun settings() = shot("11_settings") {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                SettingsScreen(SettingsUi(true, 7, 11, false, "Relay 1.1.0 · Check uplink for new versions", mapOf("count" to "3", "reply" to "OK"), "1.1.0", "Galaxy Watch4 (4FJK) · Bluetooth"), {}, {}, {}, {}, {})
            }
            BottomNav(Tabs, 2) {}
        }
    }

    @Test fun newRule() = shot("12_new_rule") {
        Box(Modifier.fillMaxSize()) {
            RulesScreen(rows.take(2), true, 0, now, { _, _ -> }, {}, {}, {})
            Box(Modifier.fillMaxSize().background(C.Bg.copy(alpha = 0.7f)))
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(C.Surface).padding(top = 22.dp)) {
                NewRuleSheet({}, {})
            }
        }
    }

    @Test fun empty() = shot("13_empty") {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) { RulesScreen(emptyList(), true, 2, now, { _, _ -> }, {}, {}, {}) }
            BottomNav(Tabs, 0) {}
        }
    }

    // ---------------- watch (1.1.0) ----------------
    private val watchOk = com.greywolf.relay.engine.WatchState(
        dlWatches = listOf(com.greywolf.relay.link.DataLayer.Node("n1", "Galaxy Watch4 (4FJK)", nearby = true)),
        wifiPairedWith = "Galaxy Watch4", wifiLastSeen = now - 6 * M, watchVersionName = "1.0.0", watchVersionCode = 1,
        latestWatchName = "1.0.0", latestWatchCode = 1, checkedAt = now)

    @Test fun watch() = shot("14_watch") {
        WatchScreen(watchOk, now, {}, {}, {}, {}, {}, {}, testResult = "✓ Delivered via Bluetooth")
    }

    /** Watch away from the phone, paired to another phone: Wi-Fi link only, a queue, and an out-of-date watch app. */
    @Test fun watchWifiQueued() = shot("15_watch_wifi_queue") {
        WatchScreen(com.greywolf.relay.engine.WatchState(wifiPairedWith = "Galaxy Watch4", wifiLastSeen = now - 40 * M, queued = 2,
            watchVersionName = "1.0.0", watchVersionCode = 1, latestWatchName = "1.0.1", latestWatchCode = 2, checkedAt = now), now, {}, {}, {}, {}, {}, {})
    }

    @Test fun notifyWatchEditor() = shot("16_notify_watch_action") {
        Box(Modifier.fillMaxSize()) {
            EditorScreen(carMode, emptyList(), EditorCallbacks())
            Box(Modifier.fillMaxSize().background(C.Bg.copy(alpha = 0.7f)))
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.94f)
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(C.Surface).padding(top = 22.dp)) {
                BlockEditor(b("watch_notify", "title" to "Phone at {battery}%", "text" to "Plug it in when you can.", "vibe" to "double",
                    "icon" to "battery", "color" to "amber", "dismiss" to "yes", "run" to "torch", "runName" to "Flashlight", "runLabel" to "Torch"),
                    PickLists(rules = listOf("car" to "Car mode", "torch" to "Flashlight", "bed" to "Bedtime lock")), {}, {})
            }
        }
    }

    /** The same editor on one tall canvas, so every field (down to the Run rule button) is checked. */
    @Config(qualifiers = "w392dp-h1500dp-xhdpi")
    @Test fun notifyWatchEditorFull() = shot("17_notify_watch_action_full") {
        Column(Modifier.fillMaxSize().background(C.Surface).padding(top = 22.dp)) {
            BlockEditor(b("watch_notify", "title" to "Phone at {battery}%", "text" to "Plug it in when you can.", "vibe" to "double",
                "icon" to "battery", "color" to "amber", "dismiss" to "yes", "run" to "torch", "runName" to "Flashlight", "runLabel" to "Torch"),
                PickLists(rules = listOf("car" to "Car mode", "torch" to "Flashlight", "bed" to "Bedtime lock")), {}, {})
        }
    }

    @Test fun pairPin() = shot("18_pair_with_pin") {
        Box(Modifier.fillMaxSize()) {
            WatchScreen(com.greywolf.relay.engine.WatchState(checkedAt = now), now, {}, {}, {}, {}, {}, {})
            Box(Modifier.fillMaxSize().background(C.Bg.copy(alpha = 0.7f)))
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(C.Surface).padding(top = 22.dp)) {
                PairSheet({}, { _, _, _ -> }, {}, initial = PairStep.EnterPin(com.greywolf.relay.link.LanPeer("w", "192.168.1.40", 40123,
                    mapOf("role" to "watch", "name" to "Galaxy Watch4 (4FJK)", "pairing" to "1"))), initialPin = "4829")
            }
        }
    }

    @Test fun watch_fs13() { fontScale = 1.3f; watch() }
    @Test fun notifyWatch_fs13() { fontScale = 1.3f; notifyWatchEditor() }

    // large text (OnePlus users often run 1.1–1.3x)
    @Test fun rules_fs13() { fontScale = 1.3f; rules() }
    @Test fun editor_fs13() { fontScale = 1.3f; editor() }
    @Test fun lock_fs13() { fontScale = 1.3f; lock() }
    @Test fun wizard_fs13() { fontScale = 1.3f; wizard() }
}
