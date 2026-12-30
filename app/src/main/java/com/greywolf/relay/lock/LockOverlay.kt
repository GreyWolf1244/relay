package com.greywolf.relay.lock

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.greywolf.relay.core.LockStyle
import com.greywolf.relay.core.Lockout
import com.greywolf.relay.core.LogEntry
import com.greywolf.relay.core.Outcome
import com.greywolf.relay.core.PinHash
import com.greywolf.relay.core.LockGate
import com.greywolf.relay.core.OneUse
import com.greywolf.relay.core.OneUsePin
import com.greywolf.relay.core.UnlockMethod
import com.greywolf.relay.core.WatchAsk
import com.greywolf.relay.core.WatchFlow
import com.greywolf.relay.engine.WatchApproval
import com.greywolf.relay.link.Verdict
import com.greywolf.relay.ui.screens.PinResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.greywolf.relay.data.LockState
import com.greywolf.relay.data.Store
import com.greywolf.relay.engine.RelayAccessibility
import com.greywolf.relay.ui.screens.LockScreen
import com.greywolf.relay.ui.theme.RelayTheme

/**
 * Relay's PIN lock: a full-screen window above every app. Hosted by the accessibility service when it's on
 * (an accessibility overlay also covers the status bar), otherwise as a "Display over other apps" window.
 *
 * - Back is swallowed; Home and Recents leave the window on top (it isn't an activity, so there's nothing to leave).
 * - The lock state is saved first, so if Relay is killed or the phone restarts, RelayService/BootReceiver put it back.
 * - Emergency call is always on the screen: it steps the lock aside for 3 minutes and opens the dialer.
 * - Wrong PINs: after the lock's set number of tries in a row (default 5), a pause (default 30 s).
 * - Unlock with the watch ("Approve on watch" / "Watch and PIN"): see [startAsk]. Every outcome goes to the Activity log.
 */
object LockOverlay {
    private val main = Handler(Looper.getMainLooper())
    private var root: View? = null
    private var wm: WindowManager? = null
    private var owner: OverlayOwner? = null
    private var aside = false

    val isShowing get() = root != null

    fun show(ctx: Context) {
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post { show(ctx) }; return }
        if (root != null || aside) return
        val store = Store.get(ctx)
        val st = store.lockState()
        if (!st.active) return
        if (st.until in 1..System.currentTimeMillis()) { store.setLock(LockState()); return }

        val a11y = RelayAccessibility.instance
        val host: Context = a11y ?: ctx.applicationContext
        val type = when {
            a11y != null -> WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            Settings.canDrawOverlays(ctx) -> WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else -> return
        }
        val w = host.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val o = OverlayOwner().also { it.start() }
        val frame = object : FrameLayout(host) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_APP_SWITCH) return true
                return super.dispatchKeyEvent(event)
            }
        }
        frame.setViewTreeLifecycleOwner(o)
        frame.setViewTreeSavedStateRegistryOwner(o)
        val style = LockStyle.from(st.style.ifEmpty { mapOf("message" to st.message) })
        if (lockout == null) lockout = Lockout(style.tries, style.waitSec * 1000L)
        frame.addView(ComposeView(host).apply {
            setContent {
                RelayTheme {
                    val w by ask.collectAsState()
                    val oneUse by store.oneUse.collectAsState()
                    val c = LocalContext.current
                    val photo = remember(style.bgPhoto, style.blur) { if (style.bg == "photo") LockPhoto.load(c, style.bgPhoto, style.blur) else null }
                    LockScreen(
                        style = style,
                        unlocksAt = st.until,
                        onSubmit = { pin -> tryUnlock(ctx, pin) },
                        onEmergency = { emergency(ctx) },
                        watch = w,
                        onUsePin = { if (WatchFlow.pinOffered(ask.value)) { ask.value = WatchFlow.usePin(ask.value); log(ctx, "Chose “Use PIN instead”") } },
                        onAskAgain = { startAsk(ctx, style, again = true) },
                        photo = photo,
                        oneUseLens = OneUse.lengths(oneUse, System.currentTimeMillis()),
                    )
                }
            }
        })
        @Suppress("DEPRECATION")
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, type,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_INSET_DECOR or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.OPAQUE,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        try {
            w.addView(frame, lp)
            root = frame; wm = w; owner = o
            o.resume()
        } catch (e: Exception) {
            o.destroy()
            return
        }
        if (style.method.usesWatch && ask.value !is WatchAsk.Waiting && ask.value != WatchAsk.Approved) startAsk(ctx, style, again = false)
        if (st.until > 0) main.postDelayed({ if (Store.get(ctx).lockState().until in 1..System.currentTimeMillis()) { log(ctx, "Unlocked by itself (timer)"); unlockNow(ctx) } },
            (st.until - System.currentTimeMillis()).coerceAtLeast(1000))
    }

    private var lockout: Lockout? = null
    /** Right PIN already typed in "Watch and PIN", waiting for the watch. */
    private var pinVerified = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val ask = MutableStateFlow<WatchAsk>(WatchAsk.Off)
    private var reqId: String? = null
    private var askJob: Job? = null

    /**
     * Ask the watch: send a signed, one-time request over every link; show "Check your watch"; if the watch hasn't
     * put the prompt up within the lock's wait (default 20 s; or no watch is paired, or it says no, or the request runs out) show the PIN pad
     * with a short line why. Approvals are only accepted for the current request id.
     */
    private fun startAsk(ctx: Context, style: LockStyle, again: Boolean) {
        val app = ctx.applicationContext
        askJob?.cancel()
        reqId?.let { WatchApproval.cancel(app, it) }
        pinVerified = false
        val st = Store.get(app).lockState()
        val req = WatchApproval.issue(app, st.ruleName, style.watchTtlSec * 1000L, style.method == UnlockMethod.BOTH)
        reqId = req.id
        ask.value = WatchAsk.Reaching(System.currentTimeMillis())
        askJob = scope.launch {
            launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                WatchApproval.verdicts.collect { v ->
                    if (v.id != req.id) return@collect
                    val before = ask.value
                    when (v) {
                        is Verdict.Shown -> ask.value = WatchFlow.shown(ask.value, req.expiresAt)
                        is Verdict.Approved -> {
                            ask.value = WatchFlow.approved(ask.value)
                            if (ask.value == WatchAsk.Approved) {
                                if (LockGate.opens(style.method, WatchAsk.Approved, pinVerified)) { log(app, "Approved on the watch → unlocked" + if (pinVerified) " (PIN was right)" else ""); unlockNow(app) }
                                else log(app, "Approved on the watch; waiting for the PIN")
                            }
                        }
                        is Verdict.Denied -> { ask.value = WatchFlow.denied(ask.value); log(app, "Denied on the watch") }
                        is Verdict.Refused -> log(app, "Ignored a watch reply: ${v.why}", Outcome.FAILED)
                    }
                    if (before is WatchAsk.Fallback && ask.value is WatchAsk.Fallback && (ask.value as WatchAsk.Fallback).lateShown && !before.lateShown)
                        log(app, "The watch showed the request late; it can still approve")
                }
            }
            launch {
                val sent = WatchApproval.send(app, req)
                if (reqId != req.id) return@launch
                if (sent.via == null) {
                    ask.value = if (sent.noWatch) WatchAsk.Fallback(WatchAsk.Why.NO_WATCH) else WatchFlow.sendFailed(ask.value)
                    log(app, "Watch ${if (sent.noWatch) "not paired" else "not reachable"} → PIN" + if (style.method == UnlockMethod.BOTH) " only" else "")
                } else log(app, (if (again) "Asked the watch again" else "Asked the watch to unlock") + " (${sent.via.label})")
            }
            while (isActive) {
                delay(250)
                val before = ask.value
                val after = WatchFlow.tick(before, System.currentTimeMillis(), style.pinAfterSec * 1000L)
                if (after != before) {
                    ask.value = after
                    if (after is WatchAsk.Fallback) log(app, when (after.why) {
                        WatchAsk.Why.NOT_CONNECTED -> "Watch didn't answer within ${WatchFlow.reachTimeout(style.pinAfterSec * 1000L) / 1000} s → PIN" + if (style.method == UnlockMethod.BOTH) " only" else ""
                        WatchAsk.Why.TIMED_OUT -> "No answer on the watch before the request expired"
                        else -> "Watch: ${after.why}"
                    })
                }
                // the request is finished (expired / answered): nothing more can arrive for it
                if (!WatchApproval.book.isOpen(req.id) && ask.value !is WatchAsk.Reaching && ask.value !is WatchAsk.Waiting) break
            }
            coroutineContext[Job]?.children?.forEach { it.cancel() }
        }
    }

    private fun stopAsk(ctx: Context) {
        askJob?.cancel(); askJob = null
        reqId?.let { WatchApproval.cancel(ctx.applicationContext, it) }
        reqId = null
        ask.value = WatchAsk.Off
        pinVerified = false
    }

    private fun log(ctx: Context, line: String, outcome: Outcome = Outcome.RAN) {
        val st = Store.get(ctx).lockState()
        Store.get(ctx).addLog(LogEntry(st.ruleId, st.ruleName.ifBlank { "Lock screen" }, System.currentTimeMillis(), outcome, "lock screen", listOf(line)))
    }

    fun tryUnlock(ctx: Context, pin: String): PinResult {
        val now = System.currentTimeMillis()
        val st = Store.get(ctx).lockState()
        val style = LockStyle.from(st.style.ifEmpty { mapOf("message" to st.message) })
        val lo = lockout ?: Lockout(style.tries, style.waitSec * 1000L).also { lockout = it }
        lo.blockedFor(now).takeIf { it > 0 }?.let { return PinResult.Wrong("Too many tries. Wait ${waitText(it)}.") }
        if (!PinHash.verify(pin, st.pinHash)) {
            // a one-use PIN opens any Relay lock once (whatever the unlock method), then it's gone
            Store.get(ctx).consumeOneUse(pin, now)?.let { used ->
                lo.hit()
                log(ctx, "Unlocked with a one-use PIN" + (if (used.label.isNotBlank()) " “${used.label}”" else "") +
                    if (used.from == OneUsePin.WATCH) " (made on the watch)" else " (set on the phone)")
                unlockNow(ctx)
                return PinResult.Unlocked
            }
            val wait = lo.miss(now)
            return if (wait > 0) { log(ctx, "Wrong PIN ${style.tries}× → locked out for ${waitText(wait)}", Outcome.FAILED); PinResult.Wrong("Too many tries. Wait ${waitText(wait)}.") }
            else PinResult.Wrong(if (lo.left <= 2) "Wrong PIN · ${lo.left} ${if (lo.left == 1) "try" else "tries"} left" else "Wrong PIN")
        }
        lo.hit()
        val w = ask.value
        if (LockGate.opens(style.method, w, true)) {
            log(ctx, when {
                style.method == UnlockMethod.BOTH && w == WatchAsk.Approved -> "Unlocked with watch approval and PIN"
                style.method == UnlockMethod.BOTH -> "Unlocked with the PIN only (watch not connected)"
                style.method == UnlockMethod.WATCH -> "Unlocked with the PIN instead of the watch"
                else -> "Unlocked with the PIN"
            })
            unlockNow(ctx)
            return PinResult.Unlocked
        }
        pinVerified = true
        return PinResult.Waiting(LockGate.pinOkButWaiting(style.method, w) ?: "PIN right. Now approve on your watch.")
    }

    private fun waitText(ms: Long): String { val s = (ms + 999) / 1000; return if (s < 60) "${s}s" else "${(s + 59) / 60} min" }

    fun unlockNow(ctx: Context) {
        Store.get(ctx).setLock(LockState())
        lockout = null
        stopAsk(ctx)
        hide()
    }

    private fun hide() {
        val r = root ?: return
        runCatching { wm?.removeViewImmediate(r) }
        owner?.destroy()
        root = null; wm = null; owner = null
    }

    private fun emergency(ctx: Context) {
        log(ctx, "Emergency call: lock stepped aside for 3 min")
        askJob?.cancel(); reqId?.let { WatchApproval.cancel(ctx.applicationContext, it) }; reqId = null; ask.value = WatchAsk.Off
        aside = true
        hide()
        val dial = Intent("com.android.phone.EmergencyDialer.DIAL").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val ok = runCatching { ctx.startActivity(dial) }.isSuccess
        if (!ok) runCatching { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:911")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        main.postDelayed({ aside = false; show(ctx) }, 3 * 60_000L)
    }
}

/** The minimum Compose needs to live in a window that isn't an Activity. */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val reg = LifecycleRegistry(this)
    private val ssc = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = reg
    override val savedStateRegistry: SavedStateRegistry get() = ssc.savedStateRegistry

    fun start() { ssc.performRestore(Bundle()); reg.currentState = Lifecycle.State.STARTED }
    fun resume() { reg.currentState = Lifecycle.State.RESUMED }
    fun destroy() { reg.currentState = Lifecycle.State.DESTROYED }
}
