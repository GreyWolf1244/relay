package com.greywolf.relay.engine

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.greywolf.relay.core.Perm
import com.greywolf.relay.core.Rule
import com.greywolf.relay.core.Catalog

/** Words and plumbing for each Android permission Relay can ask for. */
data class PermInfo(val perm: Perm, val title: String, val why: String, val icon: String, val short: String = title)

object Perms {
    val info: Map<Perm, PermInfo> = listOf(
        PermInfo(Perm.NOTIFICATIONS, "Notifications", "So “Send notification” actions can reach you.", "bell"),
        PermInfo(Perm.BATTERY, "Run in the background", "Stops Android (and OnePlus) from putting Relay to sleep.", "battery", "Battery"),
        PermInfo(Perm.OVERLAY, "Display over other apps", "Needed for the PIN lock screen and to open apps or links.", "lock", "Overlay"),
        PermInfo(Perm.EXACT_ALARMS, "Alarms & reminders", "Lets time-of-day rules fire on the minute.", "clock", "Alarms"),
        PermInfo(Perm.BLUETOOTH, "Nearby devices", "Sees which Bluetooth devices connect, like your car or buds.", "bluetooth"),
        PermInfo(Perm.LOCATION, "Location", "Android only shares the Wi-Fi network name with location access.", "wifi"),
        PermInfo(Perm.BACKGROUND_LOCATION, "Location all the time", "So Wi-Fi rules work while Relay is in the background.", "wifi", "Location"),
        PermInfo(Perm.DND_ACCESS, "Do Not Disturb access", "To change Do Not Disturb and the ringer mode.", "moon", "DND access"),
        PermInfo(Perm.WRITE_SETTINGS, "Modify system settings", "To set screen brightness.", "sun", "Settings access"),
        PermInfo(Perm.NOTIFICATION_ACCESS, "Notification access", "To react when an app posts a notification.", "bell", "Notif. access"),
        PermInfo(Perm.ACCESSIBILITY, "Accessibility", "To notice when you open or close an app. Relay reads nothing else.", "apps"),
    ).associateBy { it.perm }

    /** Wizard steps (2–4 items each). */
    val steps: List<Pair<String, List<Perm>>> = listOf(
        "The basics" to listOf(Perm.NOTIFICATIONS, Perm.BATTERY, Perm.EXACT_ALARMS),
        "Connections" to listOf(Perm.BLUETOOTH, Perm.LOCATION, Perm.BACKGROUND_LOCATION),
        "Control" to listOf(Perm.OVERLAY, Perm.DND_ACCESS, Perm.WRITE_SETTINGS),
        "Reading the phone" to listOf(Perm.NOTIFICATION_ACCESS, Perm.ACCESSIBILITY),
    )

    fun granted(ctx: Context, p: Perm): Boolean = when (p) {
        Perm.NOTIFICATIONS -> NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        Perm.BATTERY -> (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(ctx.packageName)
        Perm.OVERLAY -> Settings.canDrawOverlays(ctx)
        Perm.EXACT_ALARMS -> Build.VERSION.SDK_INT < 31 || (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
        Perm.BLUETOOTH -> Build.VERSION.SDK_INT < 31 || has(ctx, Manifest.permission.BLUETOOTH_CONNECT)
        Perm.LOCATION -> has(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
        Perm.BACKGROUND_LOCATION -> Build.VERSION.SDK_INT < 29 || has(ctx, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        Perm.DND_ACCESS -> (ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).isNotificationPolicyAccessGranted
        Perm.WRITE_SETTINGS -> Settings.System.canWrite(ctx)
        Perm.NOTIFICATION_ACCESS -> NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
        Perm.ACCESSIBILITY -> accessibilityOn(ctx)
    }

    private fun has(ctx: Context, p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED

    fun accessibilityOn(ctx: Context): Boolean {
        val on = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        val me = ComponentName(ctx, RelayAccessibility::class.java).flattenToString()
        return on.split(':').any { it.equals(me, true) }
    }

    fun all(ctx: Context): Map<Perm, Boolean> = Perm.values().associateWith { granted(ctx, it) }

    /** Runtime permissions to request in-app for [p] (empty = go to a settings screen with [intent]). */
    fun runtime(p: Perm): Array<String> = when (p) {
        Perm.NOTIFICATIONS -> if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()
        Perm.BLUETOOTH -> if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_CONNECT) else emptyArray()
        Perm.LOCATION -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        // Android 11+: asked on its own (after fine location), Android shows its "Allow all the time" page
        Perm.BACKGROUND_LOCATION -> if (Build.VERSION.SDK_INT >= 29) arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else emptyArray()
        else -> emptyArray()
    }

    fun intent(ctx: Context, p: Perm): Intent {
        val pkg = Uri.parse("package:${ctx.packageName}")
        return when (p) {
            Perm.NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
            Perm.BATTERY -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
            Perm.OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)
            Perm.EXACT_ALARMS -> if (Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg) else appDetails(pkg)
            Perm.BLUETOOTH, Perm.LOCATION, Perm.BACKGROUND_LOCATION -> appDetails(pkg)
            Perm.DND_ACCESS -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
            Perm.WRITE_SETTINGS -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, pkg)
            Perm.NOTIFICATION_ACCESS -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            Perm.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun appDetails(pkg: Uri) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)

    /** What a rule needs. Background location only matters once fine location is in. */
    fun needed(r: Rule): Set<Perm> = r.allBlocks().flatMap { Catalog.perms(it) }.toSet()

    fun missing(r: Rule, granted: Map<Perm, Boolean>): List<Perm> = needed(r).filter { granted[it] != true }.sortedBy { it.ordinal }
}
