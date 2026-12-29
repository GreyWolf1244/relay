package com.greywolf.relay.engine

import android.annotation.SuppressLint
import android.app.Service
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat
import com.greywolf.relay.core.Event
import com.greywolf.relay.core.Perm
import com.greywolf.relay.data.Store
import com.greywolf.relay.lock.LockOverlay
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * The always-on part: a foreground service (quiet, minimum-priority notification) that listens for every trigger
 * Android only reports to running apps (power, battery, screen, headphones, Bluetooth, Wi-Fi) and hands them to
 * [RelayEngine]. Restarted on boot and after updates by BootReceiver.
 */
class RelayService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var lastBattery = -1
    private var lastHeadphones: Boolean? = null
    private var lastWifiOn: Boolean? = null
    private var netCb: ConnectivityManager.NetworkCallback? = null
    private var audioCb: AudioDeviceCallback? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notifs.channels(this)
        goForeground(Store.get(this).rules.value.count { it.enabled })
        registerAll()
        runCatching { WatchLink.start(this) }
        // keep the notification count and the alarms in step with the rules
        scope.launch {
            val s = Store.get(this@RelayService)
            combine(s.rules, s.settings) { r, st -> r to st }.distinctUntilChanged().collect { (rules, st) ->
                if (!st.engineOn) { stopSelf(); return@collect }
                goForeground(rules.count { it.enabled })
                RelayEngine.scheduleTimes(this@RelayService)
            }
        }
        // a lock that was up when the process died comes straight back
        if (Store.get(this).lockState().active) main.post { LockOverlay.show(this) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    private fun goForeground(active: Int) {
        val n = Notifs.engine(this, active)
        if (Build.VERSION.SDK_INT >= 34) startForeground(Notifs.ENGINE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(Notifs.ENGINE_ID, n)
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val e: Event? = when (i.action) {
                Intent.ACTION_POWER_CONNECTED -> Event(Event.POWER, mapOf("state" to "plugged"))
                Intent.ACTION_POWER_DISCONNECTED -> Event(Event.POWER, mapOf("state" to "unplugged"))
                Intent.ACTION_SCREEN_ON -> Event(Event.SCREEN, mapOf("state" to "on"))
                Intent.ACTION_SCREEN_OFF -> Event(Event.SCREEN, mapOf("state" to "off"))
                Intent.ACTION_USER_PRESENT -> Event(Event.SCREEN, mapOf("state" to "unlocked"))
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
                    val scale = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                    val pct = if (level < 0) -1 else level * 100 / scale
                    val prev = lastBattery
                    lastBattery = pct; Live.battery = pct
                    if (prev >= 0 && pct >= 0 && prev != pct) Event(Event.BATTERY, mapOf("prev" to "$prev", "level" to "$pct")) else null
                }
                WifiManager.WIFI_STATE_CHANGED_ACTION -> {
                    val st = i.getIntExtra(WifiManager.EXTRA_WIFI_STATE, -1)
                    val on = when (st) { WifiManager.WIFI_STATE_ENABLED -> true; WifiManager.WIFI_STATE_DISABLED -> false; else -> null }
                    if (on != null && lastWifiOn != null && on != lastWifiOn) { lastWifiOn = on; Event(Event.WIFI_STATE, mapOf("state" to if (on) "on" else "off")) }
                    else { if (on != null) lastWifiOn = on; null }
                }
                BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED -> btEvent(i)
                else -> null
            }
            if (e != null) RelayEngine.handle(c, e)
        }
    }

    @SuppressLint("MissingPermission")
    private fun btEvent(i: Intent): Event? {
        @Suppress("DEPRECATION")
        val d: BluetoothDevice = (if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        else i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)) ?: return null
        val name = runCatching { d.name }.getOrNull() ?: d.address
        return if (i.action == BluetoothDevice.ACTION_ACL_CONNECTED) {
            Live.bt[d.address] = name
            Event(Event.BT_CONNECT, mapOf("address" to d.address, "name" to name))
        } else {
            Live.bt.remove(d.address)
            Event(Event.BT_DISCONNECT, mapOf("address" to d.address, "name" to name))
        }
    }

    private fun registerAll() {
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_BATTERY_CHANGED); addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED); addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        ContextCompat.registerReceiver(this, receiver, f, ContextCompat.RECEIVER_EXPORTED)
        lastWifiOn = Device.wifiOn(this)
        seedBluetooth()
        watchWifi()
        watchAudio()
    }

    /** Devices already connected when Relay starts (A2DP + headset profiles). */
    @SuppressLint("MissingPermission")
    private fun seedBluetooth() {
        if (!Perms.granted(this, Perm.BLUETOOTH)) return
        val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter ?: return
        listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET).forEach { prof ->
            runCatching {
                adapter.getProfileProxy(this, object : BluetoothProfile.ServiceListener {
                    override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                        runCatching { proxy.connectedDevices.forEach { Live.bt[it.address] = it.name ?: it.address } }
                        adapter.closeProfileProxy(profile, proxy)
                    }
                    override fun onServiceDisconnected(profile: Int) {}
                }, prof)
            }
        }
    }

    private fun watchWifi() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        Live.ssid = Device.currentSsid(this)
        val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        val cb = if (Build.VERSION.SDK_INT >= 31) object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val ssid = Device.clean((caps.transportInfo as? WifiInfo)?.ssid) ?: Device.currentSsid(this@RelayService)
                main.post { onSsid(ssid) }
            }
            override fun onLost(network: Network) { main.post { onSsid(null) } }
        } else object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { main.postDelayed({ onSsid(Device.currentSsid(this@RelayService)) }, 1500) }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { main.post { onSsid(Device.currentSsid(this@RelayService)) } }
            override fun onLost(network: Network) { main.post { onSsid(null) } }
        }
        runCatching { cm.registerNetworkCallback(req, cb); netCb = cb }
    }

    private fun onSsid(ssid: String?) {
        val old = Live.ssid
        if (ssid == old) return
        Live.ssid = ssid
        if (old != null) RelayEngine.handle(this, Event(Event.WIFI_DISCONNECT, mapOf("ssid" to old)))
        if (ssid != null) RelayEngine.handle(this, Event(Event.WIFI_CONNECT, mapOf("ssid" to ssid)))
    }

    private fun watchAudio() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        lastHeadphones = Device.headphones(am)
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = check()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = check()
            private fun check() {
                val now = Device.headphones(am)
                if (lastHeadphones != null && now != lastHeadphones) {
                    RelayEngine.handle(this@RelayService, Event(Event.HEADPHONES, mapOf("state" to if (now) "connected" else "disconnected")))
                }
                lastHeadphones = now
            }
        }
        am.registerAudioDeviceCallback(cb, main); audioCb = cb
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(receiver) }
        netCb?.let { cb -> runCatching { (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(cb) } }
        audioCb?.let { runCatching { (getSystemService(Context.AUDIO_SERVICE) as AudioManager).unregisterAudioDeviceCallback(it) } }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        fun start(ctx: Context) {
            if (!Store.get(ctx).settings.value.engineOn) return
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, RelayService::class.java)) }
        }

        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, RelayService::class.java)) }
    }
}
