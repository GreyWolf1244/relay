package com.greywolf.relay.engine

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.greywolf.relay.MainActivity
import com.greywolf.relay.R
import com.greywolf.relay.core.*
import com.greywolf.relay.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

object Notifs {
    const val ENGINE = "relay_engine"
    const val RULES = "relay_rules"
    const val ENGINE_ID = 1

    fun channels(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(ENGINE, "Relay is running", NotificationManager.IMPORTANCE_MIN).apply {
            description = "A quiet notice Android requires while Relay watches for your triggers. You can hide this channel."
            setShowBadge(false)
        })
        nm.createNotificationChannel(NotificationChannel(RULES, "Rule notifications", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Notifications your rules send."
        })
    }

    fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(ctx, 0,
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun engine(ctx: Context, active: Int): Notification = NotificationCompat.Builder(ctx, ENGINE)
        .setSmallIcon(R.drawable.ic_stat_relay)
        .setContentTitle("Relay is watching")
        .setContentText(if (active == 1) "1 rule on" else "$active rules on")
        .setOngoing(true).setSilent(true).setShowWhen(false)
        .setPriority(NotificationCompat.PRIORITY_MIN)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setContentIntent(openApp(ctx)).build()
}

/**
 * The heart of Relay: takes events from RelayService / receivers / services, decides which rules fire, runs their
 * actions (one run per rule at a time) and writes the run log.
 */
object RelayEngine {
    private const val TAG = "Relay"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val running = ConcurrentHashMap<String, Job>()

    fun handle(ctx: Context, e: Event) {
        val app = ctx.applicationContext
        val store = Store.get(app)
        if (!store.settings.value.engineOn && e.type != Event.MANUAL) return
        val snap = Device.snapshot(app, store.vars.value)
        val decisions = Decide.forEvent(store.rules.value, e, snap)
        if (decisions.isNotEmpty()) Log.d(TAG, "${e.type}: ${decisions.size} rule(s) matched")
        decisions.forEach { d -> dispatch(app, d, e, test = false) }
    }

    /** "Test run": runs one rule now, even if it's switched off, and logs it as a test. */
    fun testRun(ctx: Context, rule: Rule, skipConditions: Boolean) {
        val app = ctx.applicationContext
        val snap = Device.snapshot(app, Store.get(app).vars.value)
        val c = Evaluator.eval(rule.condition, snap)
        val d = Decide.Decision(rule, rule.triggers.firstOrNull() ?: Block("manual"), c.ok || skipConditions,
            c.lines + if (!c.ok && skipConditions) listOf("(conditions ignored for this test)") else emptyList())
        dispatch(app, d, Event(Event.MANUAL, mapOf("source" to "Test run")), test = true)
    }

    /** Shortcut / tile: rules with a "Shortcut or tile" trigger (all of them, or one by id). */
    fun manual(ctx: Context, ruleId: String?, source: String) {
        val app = ctx.applicationContext
        val store = Store.get(app)
        val snap = Device.snapshot(app, store.vars.value)
        val e = Event(Event.MANUAL, mapOf("source" to source))
        val list = if (ruleId != null) store.rules.value.filter { it.id == ruleId } else store.rules.value.filter { it.enabled }
        list.forEach { r ->
            val t = r.triggers.firstOrNull { it.type == "manual" } ?: if (ruleId != null) Block("manual") else return@forEach
            val c = Evaluator.eval(r.condition, snap)
            dispatch(app, Decide.Decision(r, t, c.ok, c.lines), e, test = false)
        }
    }

    private fun dispatch(app: Context, d: Decide.Decision, e: Event, test: Boolean) {
        val store = Store.get(app)
        val cause = Triggers.describe(e)
        val now = System.currentTimeMillis()
        if (!d.pass) {
            store.addLog(LogEntry(d.rule.id, d.rule.name, now, Outcome.SKIPPED, cause, d.lines.ifEmpty { listOf("conditions not met") }))
            return
        }
        if (running[d.rule.id]?.isActive == true) {
            store.addLog(LogEntry(d.rule.id, d.rule.name, now, Outcome.SKIPPED, cause, listOf("still running from last time")))
            return
        }
        running[d.rule.id] = scope.launch {
            val vars = store.vars.value.toMutableMap()
            val r = Runner(AndroidPerformer(app, d.rule.id, d.rule.name), { Device.snapshot(app, vars.toMap()) }, vars, onVarsChanged = { store.setVars(it) }).run(d.rule.actions)
            val outcome = when { test -> Outcome.TEST; r.failures > 0 && r.failures >= d.rule.actions.size -> Outcome.FAILED; else -> Outcome.RAN }
            store.markRun(d.rule.id, now)
            store.addLog(LogEntry(d.rule.id, d.rule.name, now, outcome, cause, d.lines + (if (d.lines.isNotEmpty() && r.lines.isNotEmpty()) listOf("—") else emptyList()) + r.lines))
        }
    }

    // ---------------- time triggers ----------------

    /** (Re)schedules one exact alarm per time trigger in enabled rules. Called on start, boot, rule changes and each alarm. */
    fun scheduleTimes(ctx: Context) {
        val app = ctx.applicationContext
        val am = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val prefs = app.getSharedPreferences("relay_alarms", Context.MODE_PRIVATE)
        val old = prefs.getStringSet("uids", emptySet()).orEmpty()
        val store = Store.get(app)
        val on = store.settings.value.engineOn
        val wanted = if (!on) emptyList() else store.rules.value.filter { it.enabled }.flatMap { r -> r.triggers.filter { it.type == "time" }.map { r to it } }
        (old - wanted.map { it.second.uid }.toSet()).forEach { am.cancel(alarmIntent(app, it, "")) }
        val now = System.currentTimeMillis()
        wanted.forEach { (r, t) ->
            val at = Triggers.nextTime(t, now, ZoneId.systemDefault())
            val pi = alarmIntent(app, t.uid, r.id)
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
        prefs.edit().putStringSet("uids", wanted.map { it.second.uid }.toSet()).apply()
    }

    private fun alarmIntent(ctx: Context, uid: String, ruleId: String): PendingIntent = PendingIntent.getBroadcast(ctx, uid.hashCode(),
        Intent(ctx, AlarmReceiver::class.java).setAction("com.greywolf.relay.TIME").putExtra("uid", uid).putExtra("rule", ruleId),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}
