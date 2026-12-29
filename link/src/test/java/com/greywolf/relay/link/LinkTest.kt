package com.greywolf.relay.link

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** The watch link's protocol: note codec, PIN pairing, sealed messages (auth, replay, staleness), frames, retry. */
class LinkTest {
    private val fast = 1_000 // PBKDF2 iterations for tests (the apps use Pairing.ITERATIONS)

    private fun pairUp(watchPin: String, typedPin: String): Pair<PairRecord, PairRecord> {
        val w = WatchPairing(watchPin, "Galaxy Watch4", fast)
        val p = PhonePairing("OnePlus 6T", fast)
        val pair2 = w.onPair1(p.pair1())
        val pair3 = p.onPair2(pair2, typedPin)
        val (watchRec, pair4) = w.onPair3(pair3)
        val phoneRec = p.onPair4(pair4)
        return phoneRec to watchRec
    }

    // ---------------- notes ----------------
    @Test fun noteRoundTrip() {
        val n = WatchNote("n1", "Battery at 15%", "Plug in soon", Vibe.DOUBLE, "battery", "amber",
            listOf(NoteButton(NoteButton.DISMISS, "Dismiss"), NoteButton(NoteButton.RUN, "Lights", "r42")), 1234L, "Low battery")
        val back = LinkJson.note(LinkJson.obj(LinkJson.bytes(LinkJson.note(n))))
        assertEquals(n, back)
    }

    @Test fun noteIsForgiving() {
        val n = LinkJson.note(JSONObject().put("vibe", "earthquake").put("icon", "nope").put("color", "plaid")
            .put("buttons", org.json.JSONArray().put(JSONObject().put("k", "format_disk")).put(JSONObject().put("k", "run").put("r", "x"))))
        assertEquals("Relay", n.title)
        assertEquals(Vibe.SHORT, n.vibe)
        assertEquals("bell", n.icon)
        assertEquals("blue", n.color)
        assertEquals(listOf(NoteButton("run", "Run", "x")), n.buttons)
    }

    @Test fun helloAndRunRoundTrip() {
        val h = Hello(Hello.WATCH, "Galaxy Watch4", 3, "1.0.2", "ab12")
        assertEquals(h, LinkJson.hello(LinkJson.hello(h)))
        val r = RunRule("rule1", "n1")
        assertEquals(r, LinkJson.run(LinkJson.run(r)))
    }

    // ---------------- pairing ----------------
    @Test fun rightPinPairsBothSidesWithTheSameKey() {
        val (phone, watch) = pairUp("482913", "482913")
        assertEquals(phone.pairId, watch.pairId)
        assertArrayEquals(phone.key, watch.key)
        assertEquals(32, phone.key.size)
        assertEquals("Galaxy Watch4", phone.peerName)
        assertEquals("OnePlus 6T", watch.peerName)
    }

    @Test fun wrongPinIsRefusedByTheWatchWhichRevealsNothing() {
        val w = WatchPairing("482913", "Watch", fast)
        val p = PhonePairing("Phone", fast)
        val pair2 = w.onPair1(p.pair1())
        assertFalse(pair2.has("confirm")) // nothing to guess the PIN against offline
        val pair3 = p.onPair2(pair2, "482914")
        val e = assertThrows(LinkError::class.java) { w.onPair3(pair3) }
        assertEquals(LinkError.WRONG_PIN, e.code)
        assertEquals(1, w.failures)
        // the phone turns the watch's refusal into the same error
        val refusal = JSONObject().put("t", "pair4").put("ok", false).put("code", LinkError.WRONG_PIN)
        assertEquals(LinkError.WRONG_PIN, assertThrows(LinkError::class.java) { p.onPair4(refusal) }.code)
    }

    @Test fun phoneRejectsAFakeWatch() {
        val p = PhonePairing("Phone", fast)
        val fake = WatchPairing("999999", "Evil", fast)   // doesn't know the real PIN
        val pair3 = p.onPair2(fake.onPair1(p.pair1()), "123456")
        assertThrows(LinkError::class.java) { fake.onPair3(pair3) }
        // even a forged "ok" without the right confirm is refused
        val forged = JSONObject().put("t", "pair4").put("ok", true).put("confirm", ByteArray(32).b64())
        assertEquals(LinkError.NOT_PAIRED, assertThrows(LinkError::class.java) { p.onPair4(forged) }.code)
    }

    @Test fun unfinishedAttemptsCountAgainstThePin() {
        val w = WatchPairing("111111", "Watch", fast)
        repeat(WatchPairing.MAX_FAILURES + 1) { w.onPair1(PhonePairing("Probe", fast).pair1()) }
        assertTrue(w.locked)
    }

    @Test fun watchRejectsAForgedConfirmAndLocksAfterFiveTries() {
        val w = WatchPairing("111111", "Watch", fast)
        repeat(WatchPairing.MAX_FAILURES) {
            val p = PhonePairing("Phone", fast)
            w.onPair1(p.pair1())
            val forged = JSONObject().put("t", "pair3").put("confirm", ByteArray(32).b64())
            assertThrows(LinkError::class.java) { w.onPair3(forged) }
        }
        assertTrue(w.locked)
        val e = assertThrows(LinkError::class.java) { w.onPair1(PhonePairing("Phone", fast).pair1()) }
        assertEquals(LinkError.LOCKED, e.code)
    }

    @Test fun pinsExpireAndLookRight() {
        val w = WatchPairing("123456", "Watch", fast, createdAt = 0)
        assertFalse(w.expired(WatchPairing.LIFETIME_MS))
        assertTrue(w.expired(WatchPairing.LIFETIME_MS + 1))
        repeat(200) { assertTrue(Pairing.validPin(Pairing.newPin())) }
        assertFalse(Pairing.validPin("12345"))
        assertFalse(Pairing.validPin("12a456"))
    }

    @Test fun eavesdropperWithADifferentPinGetsADifferentKey() {
        val (a, _) = pairUp("000001", "000001")
        val (b, _) = pairUp("000001", "000001")
        assertFalse(a.key.contentEquals(b.key)) // fresh ECDH keys every pairing
    }

    // ---------------- sealed messages ----------------
    @Test fun sealedMessagesOpenOnTheOtherSide() {
        val (phoneRec, watchRec) = pairUp("246810", "246810")
        val phone = Sealer(phoneRec, Hello.PHONE)
        val watch = Sealer(watchRec, Hello.WATCH)
        val note = LinkJson.note(WatchNote("n", "Hi {not interpolated here}", "text"))
        val frame = phone.seal("notify", note)
        assertFalse(frame.toString().contains("Hi")) // encrypted on the wire
        val opened = watch.open(frame)
        assertEquals("notify", opened.type)
        assertEquals("Hi {not interpolated here}", LinkJson.note(opened.body).title)
        val ack = watch.seal("ack", JSONObject().put("id", "n"))
        assertEquals("n", phone.open(ack).body.getString("id"))
    }

    @Test fun replayedMessageIsRefused() {
        val (phoneRec, watchRec) = pairUp("135790", "135790")
        val frame = Sealer(phoneRec, Hello.PHONE).seal("notify", JSONObject())
        val watch = Sealer(watchRec, Hello.WATCH)
        watch.open(frame)
        assertEquals(LinkError.REPLAY, assertThrows(LinkError::class.java) { watch.open(frame) }.code)
    }

    @Test fun reflectedMessageIsRefused() {
        val (phoneRec, _) = pairUp("135790", "135790")
        val phone = Sealer(phoneRec, Hello.PHONE)
        // the phone's own message bounced back to it
        assertThrows(LinkError::class.java) { phone.open(phone.seal("notify", JSONObject())) }
        val tampered = phone.seal("notify", JSONObject()).put("from", Hello.WATCH)
        assertEquals(LinkError.NOT_PAIRED, assertThrows(LinkError::class.java) { phone.open(tampered) }.code)
    }

    @Test fun tamperedOrForeignMessageIsRefused() {
        val (phoneRec, watchRec) = pairUp("975310", "975310")
        val (otherPhone, _) = pairUp("975310", "975310")
        val watch = Sealer(watchRec, Hello.WATCH)
        val f = Sealer(phoneRec, Hello.PHONE).seal("notify", JSONObject().put("x", 1))
        val c = f.getString("c").unb64().also { it[3] = (it[3].toInt() xor 1).toByte() }
        assertEquals(LinkError.NOT_PAIRED, assertThrows(LinkError::class.java) { watch.open(JSONObject(f.toString()).put("c", c.b64())) }.code)
        // a phone from another pairing
        val foreign = Sealer(otherPhone, Hello.PHONE).seal("notify", JSONObject())
        assertEquals(LinkError.NOT_PAIRED, assertThrows(LinkError::class.java) { watch.open(foreign) }.code)
        // same pair id, wrong key
        val sameIdWrongKey = Sealer(otherPhone.copy(pairId = watchRec.pairId), Hello.PHONE).seal("notify", JSONObject())
        assertEquals(LinkError.NOT_PAIRED, assertThrows(LinkError::class.java) { watch.open(sameIdWrongKey) }.code)
    }

    @Test fun staleMessageIsRefused() {
        val (phoneRec, watchRec) = pairUp("112233", "112233")
        var t = 1_000_000_000L
        val phone = Sealer(phoneRec, Hello.PHONE) { t }
        val watch = Sealer(watchRec, Hello.WATCH) { t + Sealer.WINDOW_MS + 1 }
        assertEquals(LinkError.STALE, assertThrows(LinkError::class.java) { watch.open(phone.seal("notify", JSONObject())) }.code)
        t += 5_000
        val watchOk = Sealer(watchRec, Hello.WATCH) { t + 60_000 }
        assertEquals("notify", watchOk.open(phone.seal("notify", JSONObject())).type)
    }

    // ---------------- frames + retry ----------------
    @Test fun framesRoundTripAndRejectJunk() {
        val out = ByteArrayOutputStream()
        Frames.write(out, JSONObject().put("t", "hello").put("n", "é✓"))
        Frames.write(out, JSONObject().put("t", "two"))
        val inp = ByteArrayInputStream(out.toByteArray())
        assertEquals("é✓", Frames.read(inp).getString("n"))
        assertEquals("two", Frames.read(inp).getString("t"))
        assertEquals(LinkError.BAD_FRAME, assertThrows(LinkError::class.java) { Frames.read(inp) }.code)
        val huge = ByteArrayInputStream(byteArrayOf(0x7f, 0, 0, 0))
        assertEquals(LinkError.BAD_FRAME, assertThrows(LinkError::class.java) { Frames.read(huge) }.code)
        val notJson = ByteArrayInputStream(byteArrayOf(0, 0, 0, 3, 'a'.code.toByte(), 'b'.code.toByte(), 'c'.code.toByte()))
        assertEquals(LinkError.BAD_FRAME, assertThrows(LinkError::class.java) { Frames.read(notJson) }.code)
    }

    @Test fun retryBacksOffThenSettlesAndExpires() {
        assertEquals(20_000L, Retry.delayAfter(1))
        assertEquals(60_000L, Retry.delayAfter(2))
        assertEquals(10 * 60_000L, Retry.delayAfter(5))
        assertEquals(Retry.EVERY_MS, Retry.delayAfter(9))
        assertFalse(Retry.expired(0, Retry.EXPIRE_MS))
        assertTrue(Retry.expired(0, Retry.EXPIRE_MS + 1))
    }
}
