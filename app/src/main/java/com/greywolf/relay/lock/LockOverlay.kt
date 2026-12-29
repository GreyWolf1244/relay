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
import com.greywolf.relay.core.PinHash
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
 * - Wrong PINs: after 5 in a row, 30 s pause.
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
        frame.addView(ComposeView(host).apply {
            setContent {
                RelayTheme {
                    LockScreen(
                        message = st.message,
                        unlocksAt = st.until,
                        onSubmit = { pin -> tryUnlock(ctx, pin) },
                        onEmergency = { emergency(ctx) },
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
        if (st.until > 0) main.postDelayed({ if (Store.get(ctx).lockState().until in 1..System.currentTimeMillis()) unlockNow(ctx) },
            (st.until - System.currentTimeMillis()).coerceAtLeast(1000))
    }

    private var wrong = 0
    private var coolUntil = 0L

    /** Returns null on success, or a message to show. */
    fun tryUnlock(ctx: Context, pin: String): String? {
        val now = System.currentTimeMillis()
        if (now < coolUntil) return "Too many tries. Wait ${((coolUntil - now) / 1000) + 1}s."
        val st = Store.get(ctx).lockState()
        return if (PinHash.verify(pin, st.pinHash)) { wrong = 0; unlockNow(ctx); null } else {
            wrong++
            if (wrong >= 5) { wrong = 0; coolUntil = now + 30_000; "Too many tries. Wait 30s." } else "Wrong PIN"
        }
    }

    fun unlockNow(ctx: Context) {
        Store.get(ctx).setLock(LockState())
        hide()
    }

    private fun hide() {
        val r = root ?: return
        runCatching { wm?.removeViewImmediate(r) }
        owner?.destroy()
        root = null; wm = null; owner = null
    }

    private fun emergency(ctx: Context) {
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
