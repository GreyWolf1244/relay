package com.greywolf.relay

import android.app.Application
import com.greywolf.relay.engine.Notifs
import com.greywolf.relay.engine.RelayEngine
import com.greywolf.relay.engine.RelayService
import com.greywolf.uplink.Uplink
import com.greywolf.uplink.UplinkConfig

class RelayApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifs.channels(this)
        // referenced in code so resource shrinking can never drop it again (Play services reads it by name)
        android.util.Log.d("Relay", "wear capabilities: " + resources.getStringArray(com.greywolf.relay.R.array.android_wear_capabilities).joinToString())
        initUplink(this)
        RelayService.start(this)
        runCatching { RelayEngine.scheduleTimes(this) }
    }

    companion object {
        /** In-app updates through Uplink (Daniel's Drive manifest; every APK must carry Relay's release key). */
        fun initUplink(app: Application) {
            Uplink.init(app, UplinkConfig(
                manifestFileId = BuildConfig.UPLINK_MANIFEST_ID,
                signerSha256 = listOf(BuildConfig.UPLINK_SIGNER_SHA256),
                appName = "Relay",
                // Relay's signal blue, a lighter blue and a soft mint
                accentColors = intArrayOf(0xFF8AB0FF.toInt(), 0xFFB9CCFF.toInt(), 0xFF8FE3B6.toInt()),
                notificationIcon = R.drawable.ic_stat_relay,
            ))
        }
    }
}
