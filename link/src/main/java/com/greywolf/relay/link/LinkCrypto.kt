package com.greywolf.relay.link

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class LinkError(val code: String, message: String) : Exception(message) {
    companion object {
        const val WRONG_PIN = "wrong_pin"
        const val BAD_FRAME = "bad_frame"
        const val NOT_PAIRED = "not_paired"
        const val REPLAY = "replay"
        const val STALE = "stale"
        const val LOCKED = "locked"
    }
}

internal fun ByteArray.b64(): String = Base64.getEncoder().encodeToString(this)
internal fun String.unb64(): ByteArray = try { Base64.getDecoder().decode(this) } catch (e: IllegalArgumentException) {
    throw LinkError(LinkError.BAD_FRAME, "not base64")
}

/**
 * Wi-Fi pairing with a 6-digit PIN shown on the watch and typed on the phone.
 *
 * 1. phone → watch  `pair1`: phone EC public key (P-256) + nonce + phone name
 * 2. watch → phone  `pair2`: watch public key + nonce + pair id + watch name
 * 3. phone → watch  `pair3`: phoneConfirm (proves the phone knows the PIN)
 * 4. watch → phone  `pair4`: ok + watchConfirm (proves the watch does), or a refusal
 *
 * Both sides compute an ECDH secret Z, a PIN key = PBKDF2(PIN, SHA-256(transcript)) and K = HMAC(pinKey, Z ‖ transcript).
 * The confirms are HMAC(K, "phone") / HMAC(K, "watch") and the long-term link key is HMAC(K, "link"). Someone only
 * listening learns nothing (ECDH). The watch reveals its confirm only after the phone's checks out, so a device
 * pretending to be the phone gets nothing to guess the PIN against offline: just 5 online tries per PIN (a PIN lasts
 * 3 minutes, and a wrong try or an unfinished attempt counts).
 */
object Pairing {
    const val ITERATIONS = 60_000
    private val rnd = SecureRandom()

    fun newPin(r: SecureRandom = rnd): String = (r.nextInt(900_000) + 100_000).toString()
    fun nonce(r: SecureRandom = rnd): ByteArray = ByteArray(16).also { r.nextBytes(it) }
    fun newPairId(r: SecureRandom = rnd): String = ByteArray(5).also { r.nextBytes(it) }.joinToString("") { "%02x".format(it) }

    fun keyPair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    fun transcript(phonePub: ByteArray, watchPub: ByteArray, phoneNonce: ByteArray, watchNonce: ByteArray, pairId: String): ByteArray {
        val out = ByteArrayOutputStream()
        val d = DataOutputStream(out)
        d.writeUTF("relay-pair-v1")
        listOf(phonePub, watchPub, phoneNonce, watchNonce, pairId.toByteArray()).forEach { d.writeInt(it.size); d.write(it) }
        return out.toByteArray()
    }

    data class Keys(val watchConfirm: ByteArray, val phoneConfirm: ByteArray, val linkKey: ByteArray)

    fun derive(pin: String, mine: PrivateKey, peerPub: ByteArray, transcript: ByteArray, iterations: Int = ITERATIONS): Keys {
        val peer = try { KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(peerPub)) } catch (e: Exception) {
            throw LinkError(LinkError.BAD_FRAME, "bad public key")
        }
        val z = KeyAgreement.getInstance("ECDH").run { init(mine); doPhase(peer, true); generateSecret() }
        val salt = MessageDigest.getInstance("SHA-256").digest(transcript)
        val pinKey = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(PBEKeySpec(pin.toCharArray(), salt, iterations, 256)).encoded
        val k = hmac(pinKey, z + transcript)
        return Keys(hmac(k, "watch".toByteArray()), hmac(k, "phone".toByteArray()), hmac(k, "link".toByteArray()))
    }

    fun hmac(key: ByteArray, data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

    fun validPin(pin: String) = pin.length == 6 && pin.all { it.isDigit() }
}

/** What a finished pairing leaves on each side. */
data class PairRecord(val pairId: String, val key: ByteArray, val peerName: String, val pairedAt: Long) {
    fun keyB64() = key.b64()
}

/** The watch's half of a pairing. One per PIN; create a new one (new PIN) when it expires or locks. */
class WatchPairing(
    val pin: String,
    private val watchName: String,
    private val iterations: Int = Pairing.ITERATIONS,
    val createdAt: Long = System.currentTimeMillis(),
    private val pairId: String = Pairing.newPairId(),
) {
    private val kp = Pairing.keyPair()
    private val watchNonce = Pairing.nonce()
    private var keys: Keys? = null
    private var phoneName = ""
    var failures = 0; private set
    val locked get() = failures >= MAX_FAILURES

    private class Keys(val k: Pairing.Keys)

    fun expired(now: Long) = now - createdAt > LIFETIME_MS

    fun onPair1(m: JSONObject): JSONObject {
        if (locked) throw LinkError(LinkError.LOCKED, "too many wrong PINs; a new PIN is on the watch")
        if (keys != null) failures++ // the previous attempt never finished: count it
        val phonePub = m.optString("pub").unb64()
        val phoneNonce = m.optString("nonce").unb64()
        phoneName = m.optString("name").take(40).ifBlank { "Phone" }
        val pub = kp.public.encoded
        val t = Pairing.transcript(phonePub, pub, phoneNonce, watchNonce, pairId)
        val k = Pairing.derive(pin, kp.private, phonePub, t, iterations)
        keys = Keys(k)
        return JSONObject().put("t", "pair2").put("pub", pub.b64()).put("nonce", watchNonce.b64()).put("pair", pairId).put("name", watchName)
    }

    /** Checks the phone's confirm. On success returns what to keep and the pair4 reply (with the watch's confirm); else counts a failure and throws WRONG_PIN. */
    fun onPair3(m: JSONObject, now: Long = System.currentTimeMillis()): Pair<PairRecord, JSONObject> {
        val k = keys?.k ?: throw LinkError(LinkError.BAD_FRAME, "pair3 before pair1")
        keys = null
        if (!MessageDigest.isEqual(k.phoneConfirm, m.optString("confirm").unb64())) {
            failures++
            throw LinkError(LinkError.WRONG_PIN, "wrong PIN")
        }
        return PairRecord(pairId, k.linkKey, phoneName, now) to JSONObject().put("t", "pair4").put("ok", true).put("confirm", k.watchConfirm.b64())
    }

    companion object {
        const val MAX_FAILURES = 5
        const val LIFETIME_MS = 3 * 60_000L
    }
}

/** The phone's half of a pairing. */
class PhonePairing(private val phoneName: String, private val iterations: Int = Pairing.ITERATIONS) {
    private val kp = Pairing.keyPair()
    private val phoneNonce = Pairing.nonce()
    private var record: PairRecord? = null
    private var watchConfirm: ByteArray? = null

    fun pair1(): JSONObject = JSONObject().put("t", "pair1").put("pub", kp.public.encoded.b64()).put("nonce", phoneNonce.b64()).put("name", phoneName)

    /** Derives the keys from the PIN typed on the phone. Returns the pair3 message (the phone's confirm). */
    fun onPair2(m: JSONObject, pin: String, now: Long = System.currentTimeMillis()): JSONObject {
        val watchPub = m.optString("pub").unb64()
        val pairId = m.optString("pair").filter { it.isLetterOrDigit() }.take(16)
        if (pairId.isEmpty()) throw LinkError(LinkError.BAD_FRAME, "no pair id")
        val t = Pairing.transcript(kp.public.encoded, watchPub, phoneNonce, m.optString("nonce").unb64(), pairId)
        val k = Pairing.derive(pin, kp.private, watchPub, t, iterations)
        record = PairRecord(pairId, k.linkKey, m.optString("name").take(40).ifBlank { "Watch" }, now)
        watchConfirm = k.watchConfirm
        return JSONObject().put("t", "pair3").put("confirm", k.phoneConfirm.b64())
    }

    /** The watch's answer: a refusal (wrong PIN / locked) or ok with its own confirm, which must match. */
    fun onPair4(m: JSONObject): PairRecord {
        if (m.optString("t") != "pair4" || !m.optBoolean("ok")) throw LinkError(m.optString("code").ifBlank { LinkError.WRONG_PIN }, m.optString("error").ifBlank { "the watch refused the PIN" })
        val want = watchConfirm ?: throw LinkError(LinkError.BAD_FRAME, "pair4 before pair2")
        if (!MessageDigest.isEqual(want, m.optString("confirm").unb64())) throw LinkError(LinkError.NOT_PAIRED, "that isn't the watch showing this PIN")
        return record ?: throw LinkError(LinkError.BAD_FRAME, "pair4 before pair2")
    }
}

/**
 * Seals and opens Wi-Fi messages after pairing: AES-256-GCM with the link key (so they're private and can't be
 * changed), the sender's role in the authenticated data (a message can't be bounced back), a timestamp (±10 min)
 * and a nonce that's only accepted once.
 */
class Sealer(
    private val record: PairRecord,
    /** "phone" or "watch": who I am. */
    private val me: String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val rnd = SecureRandom()
    private val seen = LinkedHashMap<String, Long>()
    private val peer = if (me == Hello.PHONE) Hello.WATCH else Hello.PHONE

    data class Opened(val type: String, val body: JSONObject, val ts: Long)

    fun seal(type: String, body: JSONObject): JSONObject {
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val plain = JSONObject().put("type", type).put("ts", clock()).put("body", body).toString().toByteArray()
        val c = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(record.key, "AES"), GCMParameterSpec(128, iv))
            updateAAD(aad(me)); doFinal(plain)
        }
        return JSONObject().put("t", "sealed").put("pair", record.pairId).put("from", me).put("n", iv.b64()).put("c", c.b64())
    }

    @Synchronized
    fun open(frame: JSONObject): Opened {
        if (frame.optString("t") != "sealed") throw LinkError(LinkError.BAD_FRAME, "not a sealed message")
        if (frame.optString("pair") != record.pairId) throw LinkError(LinkError.NOT_PAIRED, "paired with a different device")
        if (frame.optString("from") != peer) throw LinkError(LinkError.BAD_FRAME, "wrong direction")
        val n = frame.optString("n")
        val iv = n.unb64()
        if (iv.size != 12) throw LinkError(LinkError.BAD_FRAME, "bad nonce")
        val plain = try {
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(record.key, "AES"), GCMParameterSpec(128, iv))
                updateAAD(aad(peer)); doFinal(frame.optString("c").unb64())
            }
        } catch (e: LinkError) { throw e } catch (e: Exception) {
            throw LinkError(LinkError.NOT_PAIRED, "couldn't open it: not from the paired device")
        }
        val o = JSONObject(String(plain))
        val ts = o.optLong("ts")
        val now = clock()
        if (kotlin.math.abs(now - ts) > WINDOW_MS) throw LinkError(LinkError.STALE, "too old (clocks more than 10 min apart?)")
        seen.entries.removeAll { now - it.value > WINDOW_MS * 2 }
        if (seen.containsKey(n)) throw LinkError(LinkError.REPLAY, "already received")
        seen[n] = ts
        return Opened(o.optString("type"), o.optJSONObject("body") ?: JSONObject(), ts)
    }

    private fun aad(from: String) = "relay1|${record.pairId}|$from".toByteArray()

    companion object {
        const val WINDOW_MS = 10 * 60_000L
    }
}

/** Length-prefixed JSON frames over a socket: 4-byte big-endian length, then UTF-8. */
object Frames {
    const val MAX = 64 * 1024

    fun write(out: OutputStream, o: JSONObject) {
        val b = o.toString().toByteArray(Charsets.UTF_8)
        require(b.size <= MAX) { "frame too big" }
        val d = DataOutputStream(out)
        d.writeInt(b.size); d.write(b); d.flush()
    }

    fun read(inp: InputStream): JSONObject {
        val d = DataInputStream(inp)
        val n = try { d.readInt() } catch (e: EOFException) { throw LinkError(LinkError.BAD_FRAME, "connection closed") }
        if (n <= 0 || n > MAX) throw LinkError(LinkError.BAD_FRAME, "bad frame length $n")
        val b = ByteArray(n); d.readFully(b)
        return try { JSONObject(String(b, Charsets.UTF_8)) } catch (e: Exception) { throw LinkError(LinkError.BAD_FRAME, "not JSON") }
    }
}

/** When to try a queued watch notification again. */
object Retry {
    private val steps = longArrayOf(20_000, 60_000, 2 * 60_000, 5 * 60_000, 10 * 60_000)
    const val EVERY_MS = 15 * 60_000L
    /** Give up after this long and log it as failed. */
    const val EXPIRE_MS = 6 * 3600_000L

    fun delayAfter(attempts: Int): Long = if (attempts <= 0) steps[0] else if (attempts <= steps.size) steps[attempts - 1] else EVERY_MS
    fun expired(firstAt: Long, now: Long) = now - firstAt > EXPIRE_MS
}
