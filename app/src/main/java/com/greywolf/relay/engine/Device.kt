package com.greywolf.relay.engine

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.PowerManager
import com.greywolf.relay.core.Perm
import com.greywolf.relay.core.Snapshot
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap

/** Live device facts the system doesn't let us query directly (kept current by RelayService's callbacks). */
object Live {
    /** address -> name of Bluetooth devices connected since Relay started watching. */
    val bt = ConcurrentHashMap<String, String>()
    @Volatile var ssid: String? = null
    @Volatile var battery: Int = -1
}

object Device {
    fun snapshot(ctx: Context, vars: Map<String, String>): Snapshot {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        val now = LocalDateTime.now()
        return Snapshot(
            btDevices = Live.bt.toMap(),
            wifiOn = wifiOn(ctx),
            ssid = Live.ssid ?: currentSsid(ctx),
            charging = charging(ctx),
            battery = battery(ctx),
            minuteOfDay = now.hour * 60 + now.minute,
            isoDay = now.dayOfWeek.value,
            headphones = headphones(am),
            ringer = when (am.ringerMode) { AudioManager.RINGER_MODE_SILENT -> "silent"; AudioManager.RINGER_MODE_VIBRATE -> "vibrate"; else -> "normal" },
            screenOn = pm.isInteractive,
            mediaPlaying = am.isMusicActive,
            vars = vars,
        )
    }

    fun wifiOn(ctx: Context) = (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled

    /** Needs location permission + location turned on (Android's rule); null when unknown. */
    @Suppress("DEPRECATION")
    fun currentSsid(ctx: Context): String? = runCatching {
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val info = wm.connectionInfo ?: return null
        if (info.networkId == -1) return null
        clean(info.ssid)
    }.getOrNull()

    fun clean(raw: String?): String? {
        val s = raw?.trim()?.removeSurrounding("\"") ?: return null
        return if (s.isEmpty() || s == "<unknown ssid>" || s == "0x") null else s
    }

    fun battery(ctx: Context): Int {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val v = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return if (v in 0..100) v else Live.battery.coerceAtLeast(0)
    }

    fun charging(ctx: Context): Boolean {
        val i: Intent? = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val plugged = i?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        return plugged != 0
    }

    private val headphoneTypes = setOf(
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    )

    fun isHeadphone(d: AudioDeviceInfo) = d.isSink && d.type in headphoneTypes

    fun headphones(am: AudioManager) = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { isHeadphone(it) }

    /** Paired devices for the picker (empty without the Nearby devices permission). */
    @SuppressLint("MissingPermission")
    fun pairedDevices(ctx: Context): List<Pair<String, String>> = runCatching {
        if (!Perms.granted(ctx, Perm.BLUETOOTH)) return emptyList()
        val bm = ctx.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        bm.adapter?.bondedDevices.orEmpty().map { it.address to (it.name ?: it.address) }.sortedBy { it.second.lowercase() }
    }.getOrDefault(emptyList())

    /** Launchable apps for the picker. */
    fun apps(ctx: Context): List<Pair<String, String>> = runCatching {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        pm.queryIntentActivities(i, PackageManager.MATCH_ALL).map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .distinctBy { it.first }.filter { it.first != ctx.packageName }.sortedBy { it.second.lowercase() }
    }.getOrDefault(emptyList())

    fun appName(ctx: Context, pkg: String): String = runCatching {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)
}
