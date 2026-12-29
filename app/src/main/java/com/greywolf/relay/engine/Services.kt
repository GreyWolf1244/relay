package com.greywolf.relay.engine

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import com.greywolf.relay.core.Event
import com.greywolf.relay.data.Store
import com.greywolf.relay.lock.LockOverlay

/** Boot, app update and "quick boot" (some OEMs): start the engine, re-arm alarms, fire "Phone starts up". */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        RelayService.start(ctx)
        RelayEngine.scheduleTimes(ctx)
        if (i.action == Intent.ACTION_BOOT_COMPLETED || i.action == "android.intent.action.QUICKBOOT_POWERON") {
            RelayEngine.handle(ctx, Event(Event.BOOT))
        }
    }
}

/** Time-of-day triggers. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val uid = i.getStringExtra("uid") ?: return
        RelayEngine.handle(ctx, Event(Event.TIME, mapOf("uid" to uid)))
        RelayEngine.scheduleTimes(ctx)
        RelayService.start(ctx)
    }
}

/**
 * Optional accessibility service: notices app switches (App opened / closed triggers) and, when on, hosts the lock
 * screen as an accessibility overlay (sits above more of the system UI). Reads no screen content.
 */
class RelayAccessibility : AccessibilityService() {
    private var current: String? = null

    override fun onServiceConnected() {
        instance = this
        if (Store.get(this).lockState().active) LockOverlay.show(this)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        // ignore the system UI (shade, volume panel), keyboards and Relay itself
        if (pkg == "com.android.systemui" || pkg == packageName || pkg.contains("inputmethod") || pkg.endsWith(".keyboard")) return
        if (pkg == current) return
        val launchable = packageManager.getLaunchIntentForPackage(pkg) != null
        if (!launchable) return
        val old = current
        current = pkg
        if (old != null) RelayEngine.handle(this, Event(Event.APP, mapOf("pkg" to old, "event" to "closed", "name" to Device.appName(this, old))))
        RelayEngine.handle(this, Event(Event.APP, mapOf("pkg" to pkg, "event" to "opened", "name" to Device.appName(this, pkg))))
    }

    override fun onInterrupt() {}

    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    companion object { @Volatile var instance: RelayAccessibility? = null }
}

/** "Notification received" triggers. */
class RelayNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn ?: return
        if (n.packageName == packageName || n.isOngoing) return
        val x = n.notification.extras
        val text = listOfNotNull(x.getCharSequence("android.title"), x.getCharSequence("android.text"), x.getCharSequence("android.bigText"))
            .joinToString(" · ")
        RelayEngine.handle(this, Event(Event.NOTIFICATION, mapOf("pkg" to n.packageName, "text" to text, "name" to Device.appName(this, n.packageName))))
    }
}

/** Quick-settings tile: runs every enabled rule that has a "Shortcut or tile" trigger. */
class RelayTile : TileService() {
    override fun onStartListening() {
        qsTile?.apply { state = Tile.STATE_INACTIVE; label = "Relay"; updateTile() }
    }

    override fun onClick() {
        val n = Store.get(this).rules.value.count { r -> r.enabled && r.triggers.any { it.type == "manual" } }
        RelayEngine.manual(this, null, "quick-settings tile")
        Toast.makeText(this, if (n == 0) "No rules use the tile yet" else "Relay: ran $n rule${if (n == 1) "" else "s"}", Toast.LENGTH_SHORT).show()
    }
}

/** Home-screen shortcuts land here (no UI): run the rule and finish. */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        intent?.getStringExtra("rule")?.let { RelayEngine.manual(this, it, "home-screen shortcut") }
        finish()
    }
}
