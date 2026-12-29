package com.greywolf.relay

import com.greywolf.relay.core.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId

/** Condition evaluator, trigger matching, the action runner and the rule summary (pure JVM). */
class EngineTest {
    private fun b(type: String, vararg kv: Pair<String, String>) = Block(type, mapOf(*kv))
    private fun leaf(type: String, vararg kv: Pair<String, String>, not: Boolean = false) = Cond.Leaf(b(type, *kv), not)

    private val home = Snapshot(
        btDevices = mapOf("AA:BB:CC:DD:EE:FF" to "Galaxy Buds"), wifiOn = false, ssid = null, charging = false, battery = 18,
        minuteOfDay = 23 * 60, isoDay = 5, headphones = true, ringer = "vibrate", screenOn = true, mediaPlaying = false,
        vars = mapOf("count" to "3", "mode" to "school"),
    )

    // ---------------- conditions ----------------
    @Test fun emptyGroupPasses() {
        assertTrue(Evaluator.eval(Cond.Group(), home).ok)
        assertFalse(Evaluator.eval(Cond.Group(negate = true), home).ok)
    }

    @Test fun leaves() {
        assertTrue(Evaluator.leaf(b("c_bt", "device" to "aa:bb:cc:dd:ee:ff"), home))
        assertTrue(Evaluator.leaf(b("c_bt"), home))
        assertFalse(Evaluator.leaf(b("c_bt", "device" to "11:22:33:44:55:66", "deviceName" to "Car"), home))
        assertTrue(Evaluator.leaf(b("c_wifi_state", "state" to "off"), home))
        assertFalse(Evaluator.leaf(b("c_ssid"), home))
        assertTrue(Evaluator.leaf(b("c_ssid", "ssid" to "Drew Home"), home.copy(ssid = "Drew Home")))
        assertFalse(Evaluator.leaf(b("c_ssid", "ssid" to "drew home"), home.copy(ssid = "Drew Home")))
        assertTrue(Evaluator.leaf(b("c_charging", "state" to "no"), home))
        assertTrue(Evaluator.leaf(b("c_battery", "min" to "0", "max" to "20"), home))
        assertFalse(Evaluator.leaf(b("c_battery", "min" to "50", "max" to "100"), home))
        assertTrue(Evaluator.leaf(b("c_headphones", "state" to "yes"), home))
        assertTrue(Evaluator.leaf(b("c_ringer", "mode" to "vibrate"), home))
        assertTrue(Evaluator.leaf(b("c_screen", "state" to "on"), home))
        assertTrue(Evaluator.leaf(b("c_media", "state" to "no"), home))
    }

    @Test fun variableCompare() {
        assertTrue(Evaluator.leaf(b("c_var", "name" to "count", "op" to "gt", "value" to "2"), home))
        assertTrue(Evaluator.leaf(b("c_var", "name" to "count", "op" to "eq", "value" to "3.0"), home))
        assertFalse(Evaluator.leaf(b("c_var", "name" to "count", "op" to "lt", "value" to "3"), home))
        assertTrue(Evaluator.leaf(b("c_var", "name" to "mode", "op" to "has", "value" to "SCH"), home))
        assertTrue(Evaluator.leaf(b("c_var", "name" to "missing", "op" to "eq", "value" to ""), home))
        assertFalse(Evaluator.leaf(b("c_var", "name" to "mode", "op" to "gt", "value" to "1"), home))
    }

    @Test fun timeWindowCrossesMidnight() {
        val fri = 5; val sat = 6
        // Fri 22:00–07:00, Fridays only
        val friOnly = 1 shl 4
        assertTrue(Evaluator.inWindow(23 * 60, fri, 22 * 60, 7 * 60, friOnly))
        assertTrue(Evaluator.inWindow(3 * 60, sat, 22 * 60, 7 * 60, friOnly))      // belongs to Friday night
        assertFalse(Evaluator.inWindow(8 * 60, sat, 22 * 60, 7 * 60, friOnly))
        assertFalse(Evaluator.inWindow(23 * 60, sat, 22 * 60, 7 * 60, friOnly))
        // Monday 01:00 belongs to Sunday
        assertTrue(Evaluator.inWindow(60, 1, 22 * 60, 7 * 60, 1 shl 6))
        // same-day window
        assertTrue(Evaluator.inWindow(15 * 60, 2, 15 * 60, 17 * 60, Days.ALL))
        assertFalse(Evaluator.inWindow(17 * 60, 2, 15 * 60, 17 * 60, Days.ALL))
    }

    @Test fun nestedAndOrNot() {
        // (Wi-Fi off AND charging) OR NOT(battery 0–20)   -> false OR false = false
        val g = Cond.Group(all = false, children = listOf(
            Cond.Group(true, listOf(leaf("c_wifi_state", "state" to "off"), leaf("c_charging", "state" to "yes"))),
            Cond.Group(true, listOf(leaf("c_battery", "min" to "0", "max" to "20")), negate = true),
        ))
        val r = Evaluator.eval(g, home)
        assertFalse(r.ok)
        assertTrue(r.lines.any { it.contains("✓ Wi-Fi is off") })
        assertTrue(r.lines.any { it.contains("✗ charging") })
        assertTrue(r.lines.any { it.startsWith("NOT ALL of") })
        assertTrue(r.lines.any { it == "  ✓ battery is 0–20%" })
        // plug in -> first branch true
        assertTrue(Evaluator.eval(g, home.copy(charging = true)).ok)
        // negated leaf
        assertTrue(Evaluator.eval(Cond.Group(true, listOf(leaf("c_media", "state" to "yes", not = true))), home).ok)
    }

    // ---------------- triggers ----------------
    @Test fun triggerMatching() {
        val car = b("bt_connect", "device" to "11:22:33:44:55:66", "deviceName" to "Car")
        assertTrue(Triggers.matches(car, Event(Event.BT_CONNECT, mapOf("address" to "11:22:33:44:55:66", "name" to "Car"))))
        assertFalse(Triggers.matches(car, Event(Event.BT_CONNECT, mapOf("address" to "AA:BB:CC:DD:EE:FF", "name" to "Buds"))))
        assertFalse(Triggers.matches(car, Event(Event.BT_DISCONNECT, mapOf("address" to "11:22:33:44:55:66"))))
        assertTrue(Triggers.matches(b("bt_connect"), Event(Event.BT_CONNECT, mapOf("address" to "x"))))
        assertTrue(Triggers.matches(b("wifi_disconnect", "ssid" to "Drew Home"), Event(Event.WIFI_DISCONNECT, mapOf("ssid" to "Drew Home"))))
        assertFalse(Triggers.matches(b("wifi_disconnect", "ssid" to "Drew Home"), Event(Event.WIFI_DISCONNECT, mapOf("ssid" to "School"))))
        assertTrue(Triggers.matches(b("wifi_state", "state" to "off"), Event(Event.WIFI_STATE, mapOf("state" to "off"))))
        assertTrue(Triggers.matches(b("power", "state" to "unplugged"), Event(Event.POWER, mapOf("state" to "unplugged"))))
        assertTrue(Triggers.matches(b("notification", "pkg" to "com.discord", "contains" to "robotics"),
            Event(Event.NOTIFICATION, mapOf("pkg" to "com.discord", "text" to "Kyle: Robotics at 3?"))))
        assertFalse(Triggers.matches(b("notification", "contains" to "robotics"), Event(Event.NOTIFICATION, mapOf("pkg" to "x", "text" to "hi"))))
        assertTrue(Triggers.matches(b("app", "pkg" to "com.spotify.music", "event" to "closed"),
            Event(Event.APP, mapOf("pkg" to "com.spotify.music", "event" to "closed"))))
    }

    @Test fun batteryCrossingOnlyOnce() {
        val low = b("battery", "dir" to "below", "level" to "20")
        fun ev(p: Int, n: Int) = Event(Event.BATTERY, mapOf("prev" to "$p", "level" to "$n"))
        assertTrue(Triggers.matches(low, ev(21, 20)))
        assertFalse(Triggers.matches(low, ev(20, 19)))   // already below: don't fire again
        assertFalse(Triggers.matches(low, ev(19, 20)))
        val full = b("battery", "dir" to "above", "level" to "80")
        assertTrue(Triggers.matches(full, ev(79, 80)))
        assertFalse(Triggers.matches(full, ev(80, 81)))
    }

    @Test fun nextTimeRespectsDays() {
        val zone = ZoneId.of("America/Chicago")
        // Tue 2026-12-29 14:18 local
        val now = java.time.LocalDateTime.of(2026, 12, 29, 14, 18).atZone(zone).toInstant().toEpochMilli()
        val daily = b("time", "time" to "22:30", "days" to Days.ALL.toString())
        assertEquals(java.time.LocalDateTime.of(2026, 12, 29, 22, 30), java.time.Instant.ofEpochMilli(Triggers.nextTime(daily, now, zone)).atZone(zone).toLocalDateTime())
        val morning = b("time", "time" to "07:00", "days" to Days.WEEKENDS.toString())
        assertEquals(java.time.LocalDateTime.of(2027, 1, 2, 7, 0), java.time.Instant.ofEpochMilli(Triggers.nextTime(morning, now, zone)).atZone(zone).toLocalDateTime())
        // exactly at the time -> the next occurrence, not now
        val at = java.time.LocalDateTime.of(2026, 12, 29, 22, 30).atZone(zone).toInstant().toEpochMilli()
        assertEquals(java.time.LocalDateTime.of(2026, 12, 30, 22, 30), java.time.Instant.ofEpochMilli(Triggers.nextTime(daily, at, zone)).atZone(zone).toLocalDateTime())
    }

    @Test fun decideSkipsDisabledAndExplains() {
        val r1 = Rule(id = "a", name = "Car", triggers = listOf(b("power", "state" to "plugged")),
            condition = Cond.Group(true, listOf(leaf("c_wifi_state", "state" to "on"))))
        val r2 = r1.copy(id = "b", enabled = false)
        val d = Decide.forEvent(listOf(r1, r2), Event(Event.POWER, mapOf("state" to "plugged")), home)
        assertEquals(1, d.size)
        assertFalse(d[0].pass)
        assertEquals(listOf("✗ Wi-Fi is on"), d[0].lines)
        // Test run of a disabled rule still decides
        val manual = r2.copy(id = "m", triggers = listOf(b("manual")))
        assertEquals(0, Decide.forEvent(listOf(manual), Event(Event.MANUAL), home).size)
        assertEquals(1, Decide.forEvent(listOf(manual), Event(Event.MANUAL), home, onlyRule = "m").size)
    }

    // ---------------- runner ----------------
    private class Fake(val fail: Set<String> = emptySet()) : Performer {
        val done = mutableListOf<String>()
        override suspend fun perform(block: Block, snapshot: Snapshot): PerformResult {
            done += block.type + (block.params["title"]?.let { ":" + Interp.apply(it, snapshot) } ?: "")
            return if (block.type in fail) PerformResult.fail("nope") else PerformResult(true, output = if (block.type == "http") "200 OK" else null)
        }
    }

    @Test fun runnerOrderIfElseWaitStop() = runBlocking {
        val fake = Fake()
        val slept = mutableListOf<Long>()
        val vars = mutableMapOf("count" to "1")
        val steps = listOf(
            Step.Do(b("set_var", "name" to "count", "op" to "add", "value" to "2")),
            Step.If(Cond.Group(true, listOf(leaf("c_var", "name" to "count", "op" to "eq", "value" to "3"))),
                then = listOf(Step.Do(b("notify", "title" to "Count {count}, battery {battery}%"))),
                otherwise = listOf(Step.Do(b("vibrate")))),
            Step.Do(b("wait", "seconds" to "90")),
            Step.Do(b("flashlight", "mode" to "on")),
            Step.Do(b("stop")),
            Step.Do(b("toast", "text" to "never")),
        )
        val r = Runner(fake, { home }, vars, sleep = { slept += it }).run(steps)
        assertEquals(listOf("notify:Count 3, battery 18%", "flashlight"), fake.done)
        assertEquals(listOf(90_000L), slept)
        assertTrue(r.stopped)
        assertEquals(0, r.failures)
        assertEquals("3", vars["count"])
        assertTrue(r.lines.any { it.startsWith("If ") && it.endsWith("yes") })
    }

    @Test fun runnerContinuesAfterFailureAndSavesOutput() = runBlocking {
        val fake = Fake(fail = setOf("flashlight"))
        val vars = mutableMapOf<String, String>()
        val r = Runner(fake, { home }, vars, sleep = {}).run(listOf(
            Step.Do(b("flashlight", "mode" to "on")),
            Step.Do(b("http", "url" to "https://example.com", "save" to "reply")),
            Step.Do(b("set_var", "name" to "x", "value" to "{reply}!")),
        ))
        assertEquals(1, r.failures)
        assertFalse(r.stopped)
        assertEquals("200 OK", vars["reply"])
        assertEquals("200 OK!", vars["x"])
        assertTrue(r.lines[0].startsWith("✗ flashlight on: nope"))
    }

    @Test fun runnerElseBranchAndNestedIf() = runBlocking {
        val fake = Fake()
        Runner(fake, { home.copy(wifiOn = true) }, mutableMapOf(), sleep = {}).run(listOf(
            Step.If(Cond.Group(true, listOf(leaf("c_wifi_state", "state" to "off"))),
                then = listOf(Step.Do(b("toast"))),
                otherwise = listOf(Step.If(Cond.Group(false, listOf(leaf("c_charging", "state" to "yes"), leaf("c_headphones", "state" to "yes"))),
                    then = listOf(Step.Do(b("media", "cmd" to "play")))))),
        ))
        assertEquals(listOf("media"), fake.done)
    }

    @Test fun runawayLoopGuard() = runBlocking {
        val many = List(600) { Step.Do(Block("vibrate")) }
        val r = Runner(Fake(), { home }, mutableMapOf(), sleep = {}).run(many)
        assertTrue(r.stopped)
    }

    // ---------------- text ----------------
    @Test fun interpolation() {
        assertEquals("18% at 11:00 PM on no Wi-Fi, 3 {nope}", Interp.apply("{battery}% at {time} on {ssid}, {count} {nope}", home))
    }

    @Test fun summaryReadsLikeASentence() {
        val r = Rule(name = "Car",
            triggers = listOf(b("bt_connect", "device" to "AA", "deviceName" to "Galaxy Buds")),
            condition = Cond.Group(true, listOf(leaf("c_wifi_state", "state" to "off"))),
            actions = listOf(Step.Do(b("media", "cmd" to "play")), Step.Do(b("notify", "title" to "Car mode"))))
        assertEquals("When Bluetooth connects to Galaxy Buds · if Wi-Fi is off · then play music, notify “Car mode”", Summary.rule(r))
        val nested = Cond.Group(false, listOf(leaf("c_charging"), Cond.Group(true, listOf(leaf("c_media"), leaf("c_screen")), negate = true)))
        assertEquals("charging or not (media is playing and screen is on)", Summary.condition(nested))
    }

    @Test fun catalogIsComplete() {
        // every block has a sentence that doesn't crash with default params, and unique types
        assertEquals(Catalog.all.size, Catalog.all.map { it.type }.toSet().size)
        Catalog.all.forEach { d -> assertTrue(d.type, d.sentence(d.create()).isNotBlank()) }
        assertTrue(Catalog.of(Kind.TRIGGER).size >= 13)
        assertTrue(Catalog.of(Kind.CONDITION).size >= 11)
        assertTrue(Catalog.of(Kind.ACTION).size >= 18)
        assertEquals(listOf("lock"), Catalog.search(Kind.ACTION, "pin").map { it.type })
        assertTrue(Catalog.search(Kind.TRIGGER, "bluetooth").map { it.type }.containsAll(listOf("bt_connect", "bt_disconnect")))
    }

    // ---------------- watch ----------------
    @Test fun notifyWatchBlock() = runBlocking {
        val d = Catalog.byType.getValue("watch_notify")
        assertEquals(Cat.WATCH, d.cat)
        assertEquals("notify watch “Relay”", d.sentence(d.create()))
        val withRun = d.create().with("title" to "Phone at {battery}%", "run" to "r1", "runName" to "Flashlight")
        assertEquals("notify watch “Phone at {battery}%” + Flashlight button", Catalog.sentence(withRun))
        assertTrue(Catalog.missing(d.create()).isEmpty())
        assertEquals(listOf("lock", "watch_notify"), Catalog.search(Kind.ACTION, "watch").map { it.type }) // the lock can be approved on the watch
        // the runner hands it to the performer like any action
        val f = Fake()
        Runner(f, { home }, mutableMapOf(), sleep = {}).run(listOf(Step.Do(withRun)))
        assertEquals(listOf("watch_notify:Phone at 18%"), f.done)
    }

    @Test fun watchTemplateIsComplete() {
        val r = Templates.all.first { it.key == "watch_battery" }.build()
        assertTrue(r.allBlocks().all { Catalog.missing(it).isEmpty() })
        assertEquals("watch_notify", (r.actions.single() as Step.Do).block.type)
        assertEquals("When battery drops to 15% · if not charging · then notify watch “Phone at {battery}%”", Summary.rule(r))
    }
}
