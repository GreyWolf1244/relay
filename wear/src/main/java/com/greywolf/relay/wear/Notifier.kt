package com.greywolf.relay.wear

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.greywolf.relay.link.DataLayer
import com.greywolf.relay.link.Hello
import com.greywolf.relay.link.LanPeerLink
import com.greywolf.relay.link.LinkJson
import com.greywolf.relay.link.NoteButton
import com.greywolf.relay.link.NoteColors
import com.greywolf.relay.link.PairStore
import com.greywolf.relay.link.Paths
import com.greywolf.relay.link.RunRule
import com.greywolf.relay.link.Vibe
import com.greywolf.relay.link.Via
import com.greywolf.relay.link.WatchNote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Posts real Wear OS notifications. Android sets vibration per channel, so each [Vibe] has its own channel. */
object Notifier {
    const val SERVICE = "relay_link"

    fun channel(v: Vibe) = "relay_note_${v.key}"

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        Vibe.entries.forEach { v ->
            val ch = NotificationChannel(channel(v), "Relay: ${v.label.lowercase()} buzz",
                if (v == Vibe.NONE) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Notifications from your Relay rules that buzz ${v.label.lowercase()}."
                if (v == Vibe.NONE) { enableVibration(false); setSound(null, null) }
                else { enableVibration(true); vibrationPattern = v.pattern }
            }
            nm.createNotificationChannel(ch)
        }
        nm.createNotificationChannel(NotificationChannel(SERVICE, "Wi-Fi link", NotificationManager.IMPORTANCE_MIN).apply {
            description = "Shown while the Wi-Fi link to your phone is on."
            setShowBadge(false)
        })
    }

    fun icon(key: String): Int = when (key) {
        "bolt" -> R.drawable.ic_note_bolt
        "battery" -> R.drawable.ic_note_battery
        "car" -> R.drawable.ic_note_car
        "home" -> R.drawable.ic_note_home
        "moon" -> R.drawable.ic_note_moon
        "phone" -> R.drawable.ic_note_phone
        "lock" -> R.drawable.ic_note_lock
        "music" -> R.drawable.ic_note_music
        "clock" -> R.drawable.ic_note_clock
        else -> R.drawable.ic_note_bell
    }

    fun notifId(id: String) = (id.hashCode() and 0x3fffffff) + 100

    @SuppressLint("MissingPermission")
    fun post(ctx: Context, n: WatchNote): Boolean {
        if (ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        val open = PendingIntent.getActivity(ctx, notifId(n.id), Intent(ctx, MainActivity::class.java).putExtra("note", n.id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = NotificationCompat.Builder(ctx, channel(n.vibe))
            .setSmallIcon(icon(n.icon))
            .setColor(NoteColors.argb(n.color))
            .setContentTitle(n.title)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setWhen(if (n.at > 0) n.at else System.currentTimeMillis())
            .setPriority(if (n.vibe == Vibe.NONE) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
        if (n.text.isNotBlank()) b.setContentText(n.text).setStyle(NotificationCompat.BigTextStyle().bigText(n.text))
        n.buttons.forEachIndexed { i, btn ->
            val action = Intent(ctx, NoteActionReceiver::class.java).setAction(if (btn.kind == NoteButton.RUN) NoteActionReceiver.RUN else NoteActionReceiver.DISMISS)
                .putExtra("note", n.id).putExtra("rule", btn.ruleId).putExtra("label", btn.label)
            val pi = PendingIntent.getBroadcast(ctx, notifId(n.id) * 4 + i, action, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            b.addAction(if (btn.kind == NoteButton.RUN) R.drawable.ic_note_play else R.drawable.ic_note_close, btn.label, pi)
        }
        NotificationManagerCompat.from(ctx).notify(notifId(n.id), b.build())
        return true
    }

    /** A plain one-off note from Relay itself (e.g. the Wi-Fi link switched itself off). */
    @android.annotation.SuppressLint("MissingPermission")
    fun serviceNote(ctx: Context, title: String, text: String) {
        if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val n = androidx.core.app.NotificationCompat.Builder(ctx, channel(Vibe.SHORT)).setSmallIcon(R.drawable.ic_stat_relay)
            .setContentTitle(title).setContentText(text).setAutoCancel(true).build()
        NotificationManagerCompat.from(ctx).notify(91, n)
    }

    fun cancel(ctx: Context, id: String) = NotificationManagerCompat.from(ctx).cancel(notifId(id))

    /** A short follow-up on the same notification ("Asked your phone to run …"). */
    @SuppressLint("MissingPermission")
    fun followUp(ctx: Context, id: String, title: String, text: String) {
        if (ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val n = NotificationCompat.Builder(ctx, channel(Vibe.NONE)).setSmallIcon(R.drawable.ic_note_check).setColor(NoteColors.argb("blue"))
            .setContentTitle(title).setContentText(text).setAutoCancel(true).setTimeoutAfter(15_000).build()
        NotificationManagerCompat.from(ctx).notify(notifId(id), n)
    }

    /** A note just arrived (from either link): keep it, show it, refresh the tile. */
    fun receive(ctx: Context, n: WatchNote) {
        WatchHub.init(ctx)
        WatchHub.add(n)
        post(ctx, n)
    }
}

/** Taps on a notification's buttons. */
class NoteActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val id = i.getStringExtra("note") ?: return
        when (i.action) {
            DISMISS -> Notifier.cancel(ctx, id)
            RUN -> {
                val rule = i.getStringExtra("rule").orEmpty()
                val label = i.getStringExtra("label").orEmpty().ifBlank { "the rule" }
                val done = goAsync()
                PhoneLink.scope.launch {
                    val via = PhoneLink.runRule(ctx, RunRule(rule, id))
                    if (via != Via.NONE) Notifier.followUp(ctx, id, "Sent to your phone", "“$label” is running (via ${via.label.substringBefore(" (")}).")
                    else Notifier.followUp(ctx, id, "Phone not reachable", "Couldn't reach Relay on your phone. Try again near it or on the same Wi-Fi.")
                    done.finish()
                }
            }
        }
    }

    companion object {
        const val DISMISS = "com.greywolf.relay.wear.DISMISS"
        const val RUN = "com.greywolf.relay.wear.RUN"
    }
}

/** The watch talking to the phone: Data Layer first, then the Wi-Fi link. */
object PhoneLink {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun runRule(ctx: Context, r: RunRule): Via {
        if (r.ruleId.isBlank()) return Via.NONE
        DataLayer.withCapability(ctx, Paths.CAP_PHONE).forEach { node ->
            try { DataLayer.send(ctx, node.id, Paths.RUN_RULE, LinkJson.bytes(LinkJson.run(r))); return node.via } catch (_: Exception) {}
        }
        val lan = LanPeerLink(ctx, PairStore(ctx), Hello.WATCH)
        if (lan.paired) try { lan.send("run_rule", LinkJson.run(r)); return Via.WIFI } catch (_: Exception) {}
        return Via.NONE
    }

    /** Says hello so the phone knows this watch's version and flushes anything it queued. */
    suspend fun hello(ctx: Context) {
        val h = LinkJson.bytes(LinkJson.hello(WatchHub.hello(ctx)))
        DataLayer.withCapability(ctx, Paths.CAP_PHONE).forEach { node -> runCatching { DataLayer.send(ctx, node.id, Paths.HELLO, h) } }
        val lan = LanPeerLink(ctx, PairStore(ctx), Hello.WATCH)
        if (lan.paired) runCatching { lan.send("hello", LinkJson.hello(WatchHub.hello(ctx)), searchMs = 4_000) }
    }
}
