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
import java.time.LocalDateTime
import androidx.compose.ui.graphics.asImageBitmap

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

    private val night = LocalDateTime.of(2026, 12, 29, 22, 31)
    private fun lockBlock(vararg kv: Pair<String, String>) = Block("lock", mapOf("pin" to PinHash.hash("1234"), "pinLen" to "4", "message" to "Bedtime. Phone's resting.") + kv.toMap(), uid = "lock1")

    /** A stand-in photo (no image files in the repo): a dusky sky with a few soft lights, then blurred like the app does. */
    private fun demoPhoto(blur: Int): androidx.compose.ui.graphics.ImageBitmap {
        val bmp = android.graphics.Bitmap.createBitmap(540, 1170, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.LinearGradient(0f, 0f, 0f, 1170f, intArrayOf(0xFF1B2A4A.toInt(), 0xFF6A3B5A.toInt(), 0xFFE08A4A.toInt()), null, android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 540f, 1170f, p)
        p.shader = null
        p.color = 0xFF0B0E16.toInt(); c.drawRect(0f, 900f, 540f, 1170f, p)
        listOf(Triple(90f, 880f, 0xFFFFD27A), Triple(250f, 860f, 0xFFFFE6B0), Triple(420f, 890f, 0xFFFFB86A), Triple(330f, 300f, 0xFFFFF1D6)).forEach { (x, y, col) ->
            p.color = col.toInt(); c.drawCircle(x, y, if (y < 500) 46f else 22f, p)
        }
        return com.greywolf.relay.lock.LockPhoto.blurred(bmp, blur).asImageBitmap()
    }

    @Test fun lock() = shot("06_lock_screen") {
        LockScreen(LockStyle.from(lockBlock().params), 0, { PinResult.Wrong("Wrong PIN") }, {}, clock = { night }, initialDigits = "12", live = false, keySeed = 1)
    }

    @Test fun lockEditorLook() = shot("19_lock_editor_look") {
        LockEditor(lockBlock("bg" to "gradient", "bgGradient" to "aurora", "title" to "Bedtime"), {}, {}, startTab = 0)
    }

    @Test fun lockEditorKeypad() = shot("20_lock_editor_keypad") {
        LockEditor(lockBlock("bg" to "gradient", "bgGradient" to "aurora", "shuffle" to "yes"), {}, {}, startTab = 2)
    }

    @Test fun lockEditorUnlock() = shot("21_lock_editor_unlock") {
        LockEditor(lockBlock("bg" to "gradient", "bgGradient" to "ocean", "unlock" to "watch"), {}, {}, startTab = 4, previewWatch = true)
    }

    @Test fun lockGradientMinimal() = shot("22_lock_gradient_minimal") {
        LockScreen(LockStyle.from(lockBlock("bg" to "gradient", "bgGradient" to "dusk", "accent" to "violet", "clock" to "minimal", "keys" to "minimal",
            "pinLen" to "6", "title" to "Homework first", "message" to "Back at 9:00. Battery {battery}%".replace("{battery}", "64"),
            "owner" to "Daniel's phone · if found, call 218-693-1828").params), 0, { PinResult.Unlocked }, {}, clock = { night }, initialDigits = "123", live = false, keySeed = 1)
    }

    @Test fun lockPhoto() = shot("23_lock_photo_shuffled") {
        val s = LockStyle.from(lockBlock("bg" to "photo", "bgPhoto" to "demo", "bgBlur" to "40", "bgDim" to "35", "accent" to "amber", "shuffle" to "yes", "hide" to "no",
            "title" to "Phone's resting").params)
        LockScreen(s, night.plusHours(1).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(), { PinResult.Unlocked }, {}, photo = demoPhoto(40),
            clock = { night }, initialDigits = "47", live = false, keySeed = 20261229)
    }

    @Test fun lockCheckWatch() = shot("24_lock_check_watch") {
        LockScreen(LockStyle.from(lockBlock("bg" to "gradient", "bgGradient" to "ocean", "unlock" to "watch").params), 0, { PinResult.Unlocked }, {},
            watch = WatchAsk.Waiting(Long.MAX_VALUE), clock = { night }, live = false, keySeed = 1)
    }

    @Test fun lockPinFallback() = shot("25_lock_pin_fallback") {
        LockScreen(LockStyle.from(lockBlock("bg" to "gradient", "bgGradient" to "ocean", "unlock" to "watch").params), 0, { PinResult.Unlocked }, {},
            watch = WatchAsk.Fallback(WatchAsk.Why.NOT_CONNECTED), clock = { night }, initialDigits = "1", live = false, keySeed = 1)
    }

    @Test fun lockWatchAndPin() = shot("26_lock_watch_and_pin") {
        LockScreen(LockStyle.from(lockBlock("unlock" to "both", "accent" to "mint").params), 0, { PinResult.Unlocked }, {},
            watch = WatchAsk.Approved, clock = { night }, initialDigits = "", live = false, keySeed = 1)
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
    @Test fun lockEditor_fs13() { fontScale = 1.3f; lockEditorLook() }
    @Test fun lockFallback_fs13() { fontScale = 1.3f; lockPinFallback() }
    @Test fun wizard_fs13() { fontScale = 1.3f; wizard() }
}
