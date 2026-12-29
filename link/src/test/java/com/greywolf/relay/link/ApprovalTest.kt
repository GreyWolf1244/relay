package com.greywolf.relay.link

import org.junit.Assert.*
import org.junit.Test

/** "Approve on watch": one-time ids, signatures, expiry, replay on both sides, and the watch's lifetime cap. */
class ApprovalTest {
    private var phoneNow = 1_000_000L
    private var watchNow = 1_000_000L
    private val book = ApprovalBook { phoneNow }
    private val gate = ApprovalGate { watchNow }

    private fun roundTrip(r: ApprovalRequest) = ApprovalJson.req(ApprovalJson.req(r))

    @Test fun idsAndSecretsAreFreshEveryTime() {
        val a = book.issue("Bedtime", "OnePlus 6T"); val b = book.issue("Bedtime", "OnePlus 6T")
        assertNotEquals(a.id, b.id)
        assertNotEquals(a.secret, b.secret)
        assertEquals(60_000L, a.ttlMs)
        assertEquals(a, roundTrip(a))
    }

    @Test fun approveFlowsThrough() {
        val req = book.issue("Bedtime", "OnePlus 6T")
        val show = gate.admit(roundTrip(req))
        assertTrue(show is ApprovalGate.Admit.Show)
        val shown = gate.reply(req, Approvals.SHOWN)!!
        assertEquals(Verdict.Shown(req.id), book.accept(ApprovalJson.reply(ApprovalJson.reply(shown))))
        watchNow += 5_000; phoneNow += 5_000
        val yes = gate.reply(req, Approvals.APPROVE)!!
        assertEquals(Verdict.Approved(req.id), book.accept(yes))
    }

    @Test fun replayedApprovalIsRefused() {
        val req = book.issue("Bedtime", "OnePlus 6T")
        gate.admit(req)
        val yes = gate.reply(req, Approvals.APPROVE)!!
        assertTrue(book.accept(yes) is Verdict.Approved)
        val again = book.accept(yes)
        assertTrue(again is Verdict.Refused && again.why.contains("replay"))
    }

    @Test fun watchAnswersEachRequestOnlyOnce() {
        val req = book.issue("Bedtime", "OnePlus 6T")
        gate.admit(req)
        assertNotNull(gate.reply(req, Approvals.DENY))
        assertNull(gate.reply(req, Approvals.APPROVE))
    }

    @Test fun replayedRequestDoesNotPromptTwice() {
        val req = book.issue("Bedtime", "OnePlus 6T")
        assertTrue(gate.admit(req) is ApprovalGate.Admit.Show)
        val second = gate.admit(req)
        assertTrue(second is ApprovalGate.Admit.Ignore && (second as ApprovalGate.Admit.Ignore).why.contains("replay"))
    }

    @Test fun lateApprovalAfterExpiryIsRefused() {
        val req = book.issue("Bedtime", "OnePlus 6T", ttlMs = 30_000)
        gate.admit(req)
        watchNow += 31_000; phoneNow += 31_000
        val yes = gate.reply(req, Approvals.APPROVE)!!
        val v = book.accept(yes)
        assertTrue(v is Verdict.Refused && (v as Verdict.Refused).why == "expired")
    }

    @Test fun forgedOrTamperedRepliesAreRefused() {
        val req = book.issue("Bedtime", "OnePlus 6T")
        gate.admit(req)
        val deny = gate.reply(req, Approvals.DENY)!!
        // flip the decision but keep the MAC
        assertTrue(book.accept(deny.copy(decision = Approvals.APPROVE)) is Verdict.Refused)
        // a reply signed with someone else's secret
        val other = book.issue("Other", "Phone")
        val forged = ApprovalReply(req.id, Approvals.APPROVE, watchNow, Approvals.mac(other.secret.toByteArrayB64(), req.id, Approvals.APPROVE, watchNow))
        assertTrue(book.accept(forged) is Verdict.Refused)
        // the real denial still counts afterwards
        assertEquals(Verdict.Denied(req.id), book.accept(deny))
    }

    @Test fun unknownIdIsRefused() {
        val r = ApprovalReply("nope", Approvals.APPROVE, 0, "")
        assertTrue(book.accept(r) is Verdict.Refused)
    }

    @Test fun closedRequestRefusesLaterAnswers() {
        val req = book.issue("Bedtime", "OnePlus 6T")
        gate.admit(req)
        book.close(req.id) // unlocked with the PIN meanwhile
        assertFalse(book.isOpen(req.id))
        assertTrue(book.accept(gate.reply(req, Approvals.APPROVE)!!) is Verdict.Refused)
    }

    @Test fun watchIgnoresStaleAndMalformedRequests() {
        val req = book.issue("Bedtime", "OnePlus 6T", ttlMs = 30_000)
        watchNow += 30_000 + Approvals.MAX_SKEW_MS + 1
        assertTrue(gate.admit(req) is ApprovalGate.Admit.Ignore)
        assertTrue(gate.admit(req.copy(id = "short")) is ApprovalGate.Admit.Ignore)
        assertTrue(gate.admit(book.issue("x", "y").copy(secret = "AAAA")) is ApprovalGate.Admit.Ignore)
        assertTrue(gate.admit(book.issue("x", "y").copy(ttlMs = 3_600_000)) is ApprovalGate.Admit.Ignore)
    }

    @Test fun watchNeverShowsLongerThanTheRequestsLifetime() {
        // phone clock 1 min behind the watch: the watch still shows at most ttl from when it arrived, and ends near expiry
        val req = book.issue("Bedtime", "OnePlus 6T", ttlMs = 60_000)
        watchNow = phoneNow + 60_000 - 20_000 // arrives with 20 s left by the phone's clock
        val a = gate.admit(req) as ApprovalGate.Admit.Show
        assertTrue(a.deadline <= watchNow + 60_000)
        assertEquals(req.expiresAt, a.deadline)
        // a phone clock running ahead can't stretch it past ttl either
        val req2 = book.issue("Bedtime", "OnePlus 6T", ttlMs = 60_000).copy(issuedAt = watchNow + 60_000)
        val b = gate.admit(req2) as ApprovalGate.Admit.Show
        assertEquals(watchNow + 60_000, b.deadline)
    }

    @Test fun lifetimeIsClamped() {
        assertEquals(Approvals.MIN_TTL_MS, book.issue("a", "b", ttlMs = 1).ttlMs)
        assertEquals(Approvals.MAX_TTL_MS, book.issue("a", "b", ttlMs = 10_000_000).ttlMs)
    }

    private fun String.toByteArrayB64() = java.util.Base64.getDecoder().decode(this)
}
