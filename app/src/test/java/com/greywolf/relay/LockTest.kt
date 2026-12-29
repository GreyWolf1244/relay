package com.greywolf.relay

import com.greywolf.relay.core.*
import org.junit.Assert.*
import org.junit.Test

/** Lock screen options, wrong-PIN lockout, and the watch-unlock state machine (timing + fallbacks). */
class LockTest {
    @Test fun oldLocksKeepTheirLook() {
        val s = LockStyle.from(mapOf("message" to "Bedtime."))
        assertEquals(0, s.pinLen)            // any length, Unlock button
        assertFalse(s.autoSubmit)
        assertEquals(UnlockMethod.PIN, s.method)
        assertEquals("solid", s.bg)
        assertEquals(5, s.tries); assertEquals(30, s.waitSec)
        assertEquals("Bedtime.", s.message)
    }

    @Test fun parsesAndClampsEverything() {
        val s = LockStyle.from(mapOf("bg" to "photo", "bgPhoto" to "bg-1.jpg", "bgBlur" to "400", "bgDim" to "-3", "accent" to "plaid", "clock" to "minimal",
            "date" to "no", "pinLen" to "6", "keys" to "minimal", "shuffle" to "yes", "haptics" to "no", "hide" to "no", "tries" to "99", "wait" to "300",
            "unlock" to "both", "watchTtl" to "999"))
        assertEquals(100, s.blur); assertEquals(0, s.dim); assertEquals("blue", s.accent)
        assertEquals("minimal", s.clock); assertFalse(s.showDate)
        assertEquals(6, s.pinLen); assertTrue(s.autoSubmit); assertEquals(6, s.dots(2)); assertEquals(6, s.maxDigits)
        assertTrue(s.shuffle); assertFalse(s.haptics); assertFalse(s.hideDigits)
        assertEquals(10, s.tries); assertEquals(300, s.waitSec)
        assertEquals(UnlockMethod.BOTH, s.method); assertEquals(180, s.watchTtlSec)
        assertEquals(0, LockStyle.from(mapOf("pinLen" to "3")).pinLen)
    }

    @Test fun lockoutAfterSetTries() {
        val l = Lockout(3, 60_000)
        assertEquals(0, l.miss(0)); assertEquals(0, l.miss(1))
        assertEquals(60_000, l.miss(2))
        assertEquals(59_998, l.blockedFor(4))
        assertEquals(0, l.blockedFor(60_003))
        l.miss(70_000); l.hit()
        assertEquals(3, l.left)
    }

    @Test fun keypadShuffleKeepsEveryDigitOnce() {
        val plain = Keypad.order(false, 1)
        assertEquals(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "⌫"), plain)
        val a = Keypad.order(true, 42); val b = Keypad.order(true, 43)
        assertEquals((0..9).map { it.toString() }.toSet(), a.filter { it.length == 1 && it[0].isDigit() }.toSet())
        assertEquals("", a[9]); assertEquals("⌫", a[11])
        assertNotEquals(a, b)
        assertEquals(a, Keypad.order(true, 42))
    }

    // ---------------- watch flow ----------------
    @Test fun noAnswerWithin3sFallsBackToPin() {
        var s = WatchFlow.start(1_000, hasWatch = true)
        s = WatchFlow.tick(s, 3_999)
        assertTrue(s is WatchAsk.Reaching)
        s = WatchFlow.tick(s, 4_000)
        assertEquals(WatchAsk.Fallback(WatchAsk.Why.NOT_CONNECTED), s)
        assertTrue(WatchFlow.keypadVisible(UnlockMethod.WATCH, s))
        assertEquals("Watch not connected — enter PIN", WatchFlow.line(UnlockMethod.WATCH, s))
    }

    @Test fun noWatchAtAllShowsPinRightAway() {
        val s = WatchFlow.start(0, hasWatch = false)
        assertEquals(WatchAsk.Fallback(WatchAsk.Why.NO_WATCH), s)
        assertTrue(WatchFlow.keypadVisible(UnlockMethod.WATCH, s))
        assertEquals(WatchAsk.Fallback(WatchAsk.Why.NOT_CONNECTED), WatchFlow.sendFailed(WatchAsk.Reaching(0)))
    }

    @Test fun shownThenApprovedUnlocks() {
        var s = WatchFlow.start(0, true)
        s = WatchFlow.shown(s, deadline = 60_000)
        assertFalse(WatchFlow.keypadVisible(UnlockMethod.WATCH, s))
        assertEquals("Check your watch", WatchFlow.line(UnlockMethod.WATCH, s))
        s = WatchFlow.tick(s, 30_000)           // still waiting well past 3 s once the prompt is up
        assertTrue(s is WatchAsk.Waiting)
        s = WatchFlow.approved(s)
        assertTrue(LockGate.opens(UnlockMethod.WATCH, s, pinOk = false))
    }

    @Test fun promptExpiresAndDenialFallsBack() {
        var s = WatchFlow.shown(WatchFlow.start(0, true), 60_000)
        s = WatchFlow.tick(s, 60_000)
        assertEquals(WatchAsk.Fallback(WatchAsk.Why.TIMED_OUT), s)
        val d = WatchFlow.denied(WatchFlow.shown(WatchFlow.start(0, true), 60_000))
        assertEquals(WatchAsk.Fallback(WatchAsk.Why.DENIED), d)
        assertTrue(WatchFlow.keypadVisible(UnlockMethod.WATCH, d))
        assertFalse(LockGate.opens(UnlockMethod.WATCH, d, pinOk = false))
        assertTrue(LockGate.opens(UnlockMethod.WATCH, d, pinOk = true))   // PIN always works in Approve-on-watch
    }

    @Test fun usePinInsteadAndLateApproval() {
        val chose = WatchFlow.usePin(WatchFlow.shown(WatchFlow.start(0, true), 60_000))
        assertEquals(WatchAsk.Fallback(WatchAsk.Why.CHOSE_PIN), chose)
        assertNull(WatchFlow.line(UnlockMethod.WATCH, chose))
        // gave up after 3 s, then the watch came through: keypad stays, line says so, approval still counts
        val late = WatchFlow.shown(WatchFlow.tick(WatchFlow.start(0, true), 3_000), 60_000)
        assertEquals(WatchAsk.Fallback(WatchAsk.Why.NOT_CONNECTED, lateShown = true), late)
        assertTrue(WatchFlow.line(UnlockMethod.WATCH, late)!!.contains("asking now"))
        assertEquals(WatchAsk.Approved, WatchFlow.approved(late))
        // but a denial or timeout is final for that request
        assertEquals(WatchAsk.Fallback(WatchAsk.Why.DENIED), WatchFlow.approved(WatchAsk.Fallback(WatchAsk.Why.DENIED)))
    }

    @Test fun watchAndPinNeedsBothUnlessTheWatchIsUnreachable() {
        val m = UnlockMethod.BOTH
        val waiting = WatchFlow.shown(WatchFlow.start(0, true), 60_000)
        assertTrue(WatchFlow.keypadVisible(m, waiting))
        assertFalse(LockGate.opens(m, waiting, pinOk = true))
        assertEquals("PIN right. Now approve on your watch.", LockGate.pinOkButWaiting(m, waiting))
        assertFalse(LockGate.opens(m, WatchAsk.Approved, pinOk = false))
        assertTrue(LockGate.opens(m, WatchAsk.Approved, pinOk = true))
        val gone = WatchFlow.tick(WatchFlow.start(0, true), 3_000)
        assertTrue(LockGate.opens(m, gone, pinOk = true))
        assertEquals("Watch not connected — PIN only", WatchFlow.line(m, gone))
        assertTrue(LockGate.opens(m, WatchAsk.Fallback(WatchAsk.Why.NO_WATCH), pinOk = true))
        // reachable but said no / didn't answer: PIN alone isn't enough
        assertFalse(LockGate.opens(m, WatchAsk.Fallback(WatchAsk.Why.DENIED), pinOk = true))
        assertFalse(LockGate.opens(m, WatchAsk.Fallback(WatchAsk.Why.TIMED_OUT), pinOk = true))
        // came through late: it's reachable after all, so it has to approve
        assertFalse(LockGate.opens(m, WatchAsk.Fallback(WatchAsk.Why.NOT_CONNECTED, lateShown = true), pinOk = true))
    }

    @Test fun pinOnlyIgnoresTheWatch() {
        assertTrue(LockGate.opens(UnlockMethod.PIN, WatchAsk.Off, true))
        assertFalse(LockGate.opens(UnlockMethod.PIN, WatchAsk.Approved, false))
        assertTrue(WatchFlow.keypadVisible(UnlockMethod.PIN, WatchAsk.Off))
    }
}
