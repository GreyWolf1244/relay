package com.greywolf.relay

import com.greywolf.relay.core.*
import org.junit.Assert.*
import org.junit.Test

/** Tree editing, JSON round trips, PIN hashing and templates. */
class ModelTest {
    private fun b(type: String, vararg kv: Pair<String, String>) = Block(type, mapOf(*kv))

    @Test fun condTreeEditing() {
        val inner = Cond.Group(false)
        var g = Cond.Group(true, listOf(Cond.Leaf(b("c_charging")), inner))
        val l = Cond.Leaf(b("c_media"))
        g = g.addChild(inner.uid, l)
        assertEquals(l, (g.findNode(inner.uid) as Cond.Group).children.single())
        g = g.mapNode(l.uid) { it.withNegate(true) }
        assertTrue(g.findNode(l.uid)!!.negate)
        g = g.mapNode(inner.uid) { (it as Cond.Group).copy(all = true) }
        assertTrue((g.findNode(inner.uid) as Cond.Group).all)
        g = g.removeNode(inner.uid)
        assertEquals(1, g.children.size)
        assertEquals(1, g.leaves().size)
    }

    @Test fun stepTreeEditing() {
        val a = Step.Do(b("toast")); val c = Step.Do(b("vibrate"))
        val iff = Step.If()
        var s = listOf(a, iff, c)
        val inThen = Step.Do(b("media"))
        s = s.insertStep(StepSlot(iff.uid, elseBranch = false), inThen)
        s = s.insertStep(StepSlot(iff.uid, elseBranch = true), Step.Do(b("stop")))
        assertEquals(inThen, (s.findStep(iff.uid) as Step.If).then.single())
        assertEquals("stop", ((s.findStep(iff.uid) as Step.If).otherwise.single() as Step.Do).block.type)
        s = s.moveStep(c.uid, -1)
        assertEquals(listOf(a.uid, c.uid, iff.uid), s.map { it.uid })
        s = s.moveStep(a.uid, -1)        // already first: unchanged
        assertEquals(a.uid, s.first().uid)
        s = s.removeStep(inThen.uid)
        assertTrue((s.findStep(iff.uid) as Step.If).then.isEmpty())
        assertEquals(4, s.flatBlocks().size + 1)  // toast, vibrate, stop (+ the If itself)
    }

    @Test fun jsonRoundTrip() {
        Templates.all.forEach { t ->
            val r = t.build().copy(createdAt = 5, lastRunAt = 9)
            val back = RelayJson.rules(RelayJson.rules(listOf(r))).single()
            assertEquals(t.key, r, back)
        }
        val tricky = Rule(name = "Nested “quotes” & {vars}",
            triggers = listOf(b("notification", "contains" to "a\"b\n")),
            condition = Cond.Group(false, listOf(Cond.Group(true, listOf(Cond.Leaf(b("c_var", "name" to "x"), negate = true)), negate = true))),
            actions = listOf(Step.If(Cond.Group(), listOf(Step.If()), listOf(Step.Do(b("wait", "seconds" to "3"))))))
        assertEquals(tricky, RelayJson.rules(RelayJson.rules(listOf(tricky))).single())
        assertTrue(RelayJson.rules("").isEmpty())
    }

    @Test fun logAndVarsRoundTrip() {
        val e = LogEntry("r", "Car", 42, Outcome.SKIPPED, "Car connected", listOf("✗ Wi-Fi is off", "  ✓ x"))
        assertEquals(listOf(e), RelayJson.log(RelayJson.log(listOf(e))))
        assertEquals(mapOf("a" to "1", "b" to "two"), RelayJson.vars(RelayJson.vars(mapOf("a" to "1", "b" to "two"))))
    }

    @Test fun pinHashing() {
        val h = PinHash.hash("2468")
        assertTrue(PinHash.isSet(h))
        assertFalse(h.contains("2468"))
        assertTrue(PinHash.verify("2468", h))
        assertFalse(PinHash.verify("2469", h))
        assertFalse(PinHash.verify("2468", "garbage"))
        assertNotEquals(h, PinHash.hash("2468"))   // salted
        assertTrue(PinHash.validPin("1234")); assertFalse(PinHash.validPin("12")); assertFalse(PinHash.validPin("12a4"))
    }

    @Test fun duplicateGetsFreshIds() {
        val r = Templates.all.first { it.key == "bedtime" }.build()
        val d = r.duplicated(100)
        assertNotEquals(r.id, d.id)
        assertEquals("Bedtime lock copy", d.name)
        assertTrue(r.allBlocks().map { it.uid }.intersect(d.allBlocks().map { it.uid }.toSet()).isEmpty())
        assertEquals(Summary.rule(r), Summary.rule(d))
    }

    @Test fun templatesAreUsable() {
        assertTrue(Templates.all.size in 4..8)
        Templates.all.forEach { t ->
            val r = t.build()
            assertTrue(t.key, r.triggers.isNotEmpty() && r.actions.isNotEmpty())
            r.allBlocks().forEach { assertNotNull("${t.key}/${it.type}", it.def) }
        }
        // the bedtime lock asks for a PIN before it can run
        val lock = Templates.all.first { it.key == "bedtime" }.build().actions.flatBlocks().first { it.type == "lock" }
        assertEquals(listOf("pin"), Catalog.missing(lock).map { it.key })
    }

    @Test fun clockAndDays() {
        assertEquals(1350, Clock.parse("22:30"))
        assertEquals(7, Clock.parse("bad", 7))
        assertEquals("10:30 PM", Clock.label(1350))
        assertEquals("12:05 AM", Clock.label(5))
        assertEquals("weekdays", Days.label(Days.WEEKDAYS))
        assertEquals("Sun–Thu", Days.label(0b1001111))
        assertTrue(Days.has(0, 3))
        assertFalse(Days.has(Days.WEEKDAYS, 6))
        assertEquals("1h 30m", Fmt.duration(5400))
        assertEquals("5 min", Fmt.duration(300))
    }
}
