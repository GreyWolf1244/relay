package com.greywolf.relay.engine

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.KeyEvent
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.greywolf.relay.R
import com.greywolf.relay.core.Block
import com.greywolf.relay.core.LockStyle
import com.greywolf.relay.core.UnlockMethod
import com.greywolf.relay.core.Interp
import com.greywolf.relay.core.Perm
import com.greywolf.relay.core.PerformResult
import com.greywolf.relay.core.Performer
import com.greywolf.relay.core.PinHash
import com.greywolf.relay.core.Snapshot
import com.greywolf.relay.data.LockState
import com.greywolf.relay.data.Store
import com.greywolf.relay.lock.LockOverlay
import com.greywolf.relay.link.NoteButton
import com.greywolf.relay.link.NoteColors
import com.greywolf.relay.link.NoteIcons
import com.greywolf.relay.link.Vibe
import com.greywolf.relay.link.WatchNote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume

/** Does each action for real on the phone. Every failure becomes a readable message in the run log. */
class AndroidPerformer(private val ctx: Context, private val ruleId: String = "", private val ruleName: String = "") : Performer {
    private val main = Handler(Looper.getMainLooper())

    override suspend fun perform(block: Block, snapshot: Snapshot): PerformResult {
        fun t(k: String) = Interp.apply(block.p(k), snapshot)
        return when (block.type) {
            "notify" -> notify(t("title").ifBlank { "Relay" }, t("text"))
            "flashlight" -> Torch.set(ctx, block.p("mode").ifBlank { "toggle" })
            "media" -> media(block.p("cmd").ifBlank { "play" })
            "volume" -> volume(block.p("stream").ifBlank { "media" }, block.int("level", 60))
            "ringer" -> ringer(block.p("mode").ifBlank { "vibrate" })
            "dnd" -> dnd(block.p("mode").ifBlank { "alarms" })
            "lock" -> lock(block, snapshot)
            "launch" -> launch(block.p("pkg"))
            "url" -> openUrl(t("url"))
            "vibrate" -> vibrate(block.p("pattern").ifBlank { "short" })
            "toast" -> { onMain { Toast.makeText(ctx, t("text").ifBlank { "Done" }, Toast.LENGTH_SHORT).show() }; PerformResult.ok() }
            "speak" -> Speech.say(ctx, t("text"))
            "brightness" -> brightness(block.p("mode") == "auto", block.int("level", 30))
            "wifi_toggle" -> openPanel(if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS), "opened the Wi-Fi panel")
            "bt_toggle" -> openPanel(Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "opened Bluetooth settings")
            "http" -> http(block.p("method").ifBlank { "GET" }, t("url"), t("body"))
            "watch_notify" -> watch(block, t("title").ifBlank { "Relay" }, t("text"))
            else -> PerformResult.fail("unknown action ${block.type}")
        }
    }

    private fun onMain(f: () -> Unit) = main.post { runCatching(f) }

    @SuppressLint("MissingPermission")
    private fun notify(title: String, text: String): PerformResult {
        if (!Perms.granted(ctx, Perm.NOTIFICATIONS)) return PerformResult.fail("notifications are off for Relay")
        val n = NotificationCompat.Builder(ctx, Notifs.RULES)
            .setSmallIcon(R.drawable.ic_stat_relay).setContentTitle(title)
            .apply { if (text.isNotBlank()) setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text)) }
            .setContentIntent(Notifs.openApp(ctx)).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_HIGH).build()
        NotificationManagerCompat.from(ctx).notify((SystemClock.elapsedRealtime() % 100_000).toInt() + 1000, n)
        return PerformResult.ok()
    }

    private fun media(cmd: String): PerformResult {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val code = when (cmd) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        val t = SystemClock.uptimeMillis()
        am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        am.dispatchMediaKeyEvent(KeyEvent(t, t + 20, KeyEvent.ACTION_UP, code, 0))
        return PerformResult.ok()
    }

    private fun volume(stream: String, pct: Int): PerformResult {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val s = when (stream) {
            "ring" -> AudioManager.STREAM_RING; "notification" -> AudioManager.STREAM_NOTIFICATION
            "alarm" -> AudioManager.STREAM_ALARM; else -> AudioManager.STREAM_MUSIC
        }
        val max = am.getStreamMaxVolume(s)
        val idx = Math.round(max * pct.coerceIn(0, 100) / 100f)
        return try { am.setStreamVolume(s, idx, 0); PerformResult.ok("$idx/$max") } catch (e: SecurityException) {
            PerformResult.fail("Android blocked it (Do Not Disturb is on; grant Do Not Disturb access)")
        }
    }

    private fun ringer(mode: String): PerformResult {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return try {
            am.ringerMode = when (mode) { "silent" -> AudioManager.RINGER_MODE_SILENT; "normal" -> AudioManager.RINGER_MODE_NORMAL; else -> AudioManager.RINGER_MODE_VIBRATE }
            PerformResult.ok()
        } catch (e: SecurityException) { PerformResult.fail("needs Do Not Disturb access") }
    }

    private fun dnd(mode: String): PerformResult {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) return PerformResult.fail("needs Do Not Disturb access")
        nm.setInterruptionFilter(when (mode) {
            "off" -> NotificationManager.INTERRUPTION_FILTER_ALL
            "priority" -> NotificationManager.INTERRUPTION_FILTER_PRIORITY
            "none" -> NotificationManager.INTERRUPTION_FILTER_NONE
            else -> NotificationManager.INTERRUPTION_FILTER_ALARMS
        })
        return PerformResult.ok()
    }

    private fun lock(b: Block, snapshot: Snapshot): PerformResult {
        val hash = b.p("pin")
        if (!PinHash.isSet(hash)) return PerformResult.fail("no PIN set on this lock")
        if (!Perms.granted(ctx, Perm.OVERLAY) && RelayAccessibility.instance == null) return PerformResult.fail("needs “Display over other apps”")
        val auto = b.int("auto", 0)
        val style = LockStyle.KEYS.mapNotNull { k -> b.params[k]?.let { k to it } }.toMap().toMutableMap()
        for (k in listOf("title", "message", "owner")) style[k]?.let { style[k] = Interp.apply(it, snapshot) }
        if (style["message"].isNullOrBlank() && !b.params.containsKey("message")) style["message"] = "Phone's resting."
        val st = LockState(true, hash, style["message"].orEmpty(), if (auto > 0) System.currentTimeMillis() + auto * 60_000L else 0, ruleName, style, ruleId)
        Store.get(ctx).setLock(st)
        onMain { LockOverlay.show(ctx) }
        val m = LockStyle.from(style).method
        return PerformResult.ok(if (m == UnlockMethod.PIN) "" else m.label.lowercase())
    }

    private fun launch(pkg: String): PerformResult {
        if (pkg.isBlank()) return PerformResult.fail("no app picked")
        val i = ctx.packageManager.getLaunchIntentForPackage(pkg) ?: return PerformResult.fail("app isn't installed")
        return start(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "")
    }

    private fun openUrl(url: String): PerformResult {
        if (url.isBlank() || url == "https://") return PerformResult.fail("no link")
        return start(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), "")
    }

    private fun openPanel(i: Intent, msg: String) = start(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), msg)

    private fun start(i: Intent, msg: String): PerformResult = try {
        ctx.startActivity(i)
        if (!Settings.canDrawOverlays(ctx) && Build.VERSION.SDK_INT >= 29) PerformResult.ok("may be blocked in the background without “Display over other apps”")
        else PerformResult.ok(msg)
    } catch (e: Exception) { PerformResult.fail(e.message ?: "couldn't open it") }

    @Suppress("DEPRECATION")
    private fun vibrate(pattern: String): PerformResult {
        val v: Vibrator = if (Build.VERSION.SDK_INT >= 31) (ctx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        else ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        val wave = when (pattern) { "long" -> longArrayOf(0, 700); "double" -> longArrayOf(0, 90, 110, 90); else -> longArrayOf(0, 120) }
        v.vibrate(VibrationEffect.createWaveform(wave, -1))
        return PerformResult.ok()
    }

    private fun brightness(auto: Boolean, pct: Int): PerformResult {
        if (!Settings.System.canWrite(ctx)) return PerformResult.fail("needs “Modify system settings”")
        val cr = ctx.contentResolver
        return if (auto) {
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC); PerformResult.ok()
        } else {
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (pct.coerceIn(1, 100) * 255 / 100).coerceAtLeast(1)); PerformResult.ok()
        }
    }

    private suspend fun watch(b: Block, title: String, text: String): PerformResult {
        val buttons = buildList {
            if (b.p("dismiss") != "no") add(NoteButton(NoteButton.DISMISS, "Dismiss"))
            if (b.p("run").isNotBlank()) add(NoteButton(NoteButton.RUN, b.p("runLabel").ifBlank { b.p("runName").ifBlank { "Run" } }.take(24), b.p("run")))
        }
        val note = WatchNote("w${System.currentTimeMillis()}-${b.uid.take(4)}", title, text, Vibe.of(b.p("vibe")), NoteIcons.of(b.p("icon")),
            NoteColors.of(b.p("color")), buttons, System.currentTimeMillis(), ruleName)
        return when (val d = WatchLink.deliver(ctx, note, ruleId)) {
            is Delivery.Delivered -> PerformResult.ok("delivered via ${d.via.label}")
            is Delivery.Queued -> PerformResult.ok("queued: ${d.reason}; retrying for up to 6 h")
            is Delivery.Failed -> PerformResult.fail(d.reason)
        }
    }

    private suspend fun http(method: String, url: String, body: String): PerformResult = withContext(Dispatchers.IO) {
        if (!url.startsWith("http")) return@withContext PerformResult.fail("not a web address")
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 15_000; c.readTimeout = 20_000; c.requestMethod = method
            c.setRequestProperty("User-Agent", "Relay/1.0 (Android)")
            if (method == "POST") {
                c.doOutput = true
                c.setRequestProperty("Content-Type", if (body.trimStart().startsWith("{")) "application/json" else "text/plain; charset=utf-8")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty().take(2000)
            c.disconnect()
            if (code < 400) PerformResult(true, "HTTP $code", text) else PerformResult(false, "HTTP $code", text)
        } catch (e: Exception) { PerformResult.fail(e.message ?: "request failed") }
    }
}

/** Flashlight with real state tracking (so Toggle knows what "on" is, even when another app changed it). */
object Torch {
    @Volatile private var on = false
    private var registered = false

    @Synchronized private fun watch(cm: CameraManager) {
        if (registered) return
        registered = true
        cm.registerTorchCallback(object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { on = enabled }
        }, Handler(Looper.getMainLooper()))
    }

    fun set(ctx: Context, mode: String): PerformResult {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        watch(cm)
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            ?: return PerformResult.fail("this phone has no flashlight")
        val target = when (mode) { "on" -> true; "off" -> false; else -> !on }
        return try { cm.setTorchMode(id, target); on = target; PerformResult.ok(if (target) "on" else "off") } catch (e: Exception) {
            PerformResult.fail("camera is busy")
        }
    }
}

/** Text-to-speech, started on first use. */
object Speech {
    private var tts: TextToSpeech? = null
    private var ready = false

    suspend fun say(ctx: Context, text: String): PerformResult {
        if (text.isBlank()) return PerformResult.fail("nothing to say")
        val ok = withTimeoutOrNull(8_000) { ensure(ctx) } ?: false
        if (!ok) return PerformResult.fail("text-to-speech isn't available")
        tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "relay-${SystemClock.elapsedRealtime()}")
        return PerformResult.ok()
    }

    private suspend fun ensure(ctx: Context): Boolean = withContext(Dispatchers.Main) {
        if (ready) return@withContext true
        suspendCancellableCoroutine { cont ->
            tts = TextToSpeech(ctx.applicationContext) { status ->
                ready = status == TextToSpeech.SUCCESS
                if (cont.isActive) cont.resume(ready)
            }
        }
    }
}
