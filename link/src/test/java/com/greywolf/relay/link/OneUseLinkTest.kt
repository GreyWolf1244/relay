package com.greywolf.relay.link

import org.junit.Assert.*
import org.junit.Test

class OneUseLinkTest {
    private val now = 1_800_000_000_000L
    private fun g(pin: String = OneUseLink.newPin(), ttl: Long = 3_600_000L, at: Long = now, id: String = OneUseLink.newId()) = OneUseGrant(id, pin, ttl, at)

    @Test fun freshGrantIsAccepted() { assertNull(OneUseLink.problem(g(), now) { false }) }

    @Test fun replayIsRefused() { val x = g(); assertEquals("already used", OneUseLink.problem(x, now) { it == x.id }) }

    @Test fun badPinsExpiryAndClocksAreRefused() {
        assertEquals("bad PIN", OneUseLink.problem(g(pin = "12"), now) { false })
        assertEquals("bad PIN", OneUseLink.problem(g(pin = "12ab56"), now) { false })
        assertEquals("bad expiry", OneUseLink.problem(g(ttl = 0), now) { false })
        assertEquals("bad expiry", OneUseLink.problem(g(ttl = 2 * 86_400_000L), now) { false })
        assertNotNull(OneUseLink.problem(g(at = now - 11 * 60_000L), now) { false })
        assertNotNull(OneUseLink.problem(g(at = now + 11 * 60_000L), now) { false })
        assertEquals("bad id", OneUseLink.problem(g(id = "x"), now) { false })
    }

    @Test fun pinsAreRandomAndNotTrivial() {
        val seen = HashSet<String>()
        repeat(300) {
            val p = OneUseLink.newPin()
            assertEquals(6, p.length); assertTrue(p.all { it.isDigit() })
            assertTrue(p.toSet().size > 1); assertNotEquals("123456", p); assertNotEquals("654321", p)
            seen += p
        }
        assertTrue(seen.size > 290)
    }

    @Test fun codecRoundTrips() {
        val x = g()
        assertEquals(x, OneUseLink.grant(OneUseLink.grant(x)))
        val a = OneUseAck(x.id, true, now + 5, "", "ONEPLUS A6013")
        assertEquals(a, OneUseLink.ack(OneUseLink.ack(a)))
    }
}
