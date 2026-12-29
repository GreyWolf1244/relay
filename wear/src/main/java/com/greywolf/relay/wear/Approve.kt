package com.greywolf.relay.wear

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.greywolf.relay.link.*
import com.greywolf.relay.wear.ui.ApprovePrompt
import com.greywolf.relay.wear.ui.ApproveUi
import com.greywolf.relay.wear.ui.RelayWearTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The watch's half of "Approve on watch": admit a request through the [ApprovalGate] (once per id, not stale), tell
 * the phone it's showing, put up the full-screen prompt with a buzz, and send back a signed approve / deny.
 * Replies go back the way the request came (Data Layer to that phone, or the Wi-Fi link), falling back to the other.
 */
object ApproveHub {
    private const val TAG = "RelayApprove"
    const val CHANNEL = "relay_unlock"
    private const val NOTIF_ID = 77
    private val gate = ApprovalGate()

    /** How the request reached us, so the answer can go back the same way. */
    data class Origin(val via: Via, val nodeId: String = "")

    private val _ui = MutableStateFlow<ApproveUi?>(null)
    val ui: StateFlow<ApproveUi?> = _ui.asStateFlow()
    private var current: Pair<ApprovalRequest, Origin>? = null
    private var timer: Job? = null

    fun channel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Unlock requests", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Your phone asking to be unlocked (Approve on watch)."
            enableVibration(true); vibrationPattern = longArrayOf(0, 260, 140, 260)
        })
    }

    /**
     * A request arrived. Returns the "shown" reply when it was admitted (the Wi-Fi link sends it back in its answer;
     * the Data Layer path sends it as a message), or null when it was ignored (replay, stale, malformed).
     */
    fun receive(ctx: Context, req: ApprovalRequest, origin: Origin): ApprovalReply? {
        val app = ctx.applicationContext
        val a = gate.admit(req)
        if (a !is ApprovalGate.Admit.Show) { Log.i(TAG, "ignored request: ${(a as ApprovalGate.Admit.Ignore).why}"); return null }
        current = req to origin
        _ui.value = ApproveUi(req.rule, req.phone, a.deadline, needsPin = req.mode == "both", stage = ApproveUi.Stage.ASK)
        timer?.cancel()
        timer = PhoneLink.scope.launch {
            delay((a.deadline - System.currentTimeMillis()).coerceAtLeast(0))
            if (current?.first?.id == req.id && _ui.value?.stage == ApproveUi.Stage.ASK) finish(app, ApproveUi.Stage.EXPIRED)
        }
        raise(app, req)
        return gate.reply(req, Approvals.SHOWN)
    }

    /** Over the Data Layer the "shown" reply is its own message. */
    fun receiveFromDataLayer(ctx: Context, req: ApprovalRequest, nodeId: String) {
        val shown = receive(ctx, req, Origin(Via.BLUETOOTH, nodeId)) ?: return
        PhoneLink.scope.launch { send(ctx.applicationContext, shown, Origin(Via.BLUETOOTH, nodeId)) }
    }

    fun cancel(ctx: Context, id: String) {
        if (current?.first?.id != id) return
        finish(ctx.applicationContext, ApproveUi.Stage.CLOSED)
    }

    /** Approve (after the swipe) or deny, from the prompt. */
    fun answer(ctx: Context, approve: Boolean) {
        val app = ctx.applicationContext
        val (req, origin) = current ?: return
        if (_ui.value?.stage != ApproveUi.Stage.ASK) return
        val r = gate.reply(req, if (approve) Approvals.APPROVE else Approvals.DENY) ?: return
        _ui.value = _ui.value?.copy(stage = ApproveUi.Stage.SENDING)
        PhoneLink.scope.launch {
            val ok = send(app, r, origin)
            finish(app, when {
                !ok -> ApproveUi.Stage.NO_PHONE
                approve -> ApproveUi.Stage.APPROVED
                else -> ApproveUi.Stage.DENIED
            })
        }
    }

    private fun finish(app: Context, stage: ApproveUi.Stage) {
        timer?.cancel()
        NotificationManagerCompat.from(app).cancel(NOTIF_ID)
        _ui.value = _ui.value?.copy(stage = stage)
        if (stage == ApproveUi.Stage.CLOSED || stage == ApproveUi.Stage.EXPIRED) current = null
    }

    fun dismissed() { if (_ui.value?.stage != ApproveUi.Stage.ASK) { _ui.value = null; current = null } }

    private suspend fun send(app: Context, r: ApprovalReply, origin: Origin): Boolean {
        val bytes = LinkJson.bytes(ApprovalJson.reply(r))
        val lan = LanPeerLink(app, PairStore(app), Hello.WATCH)
        suspend fun viaDl(): Boolean {
            if (origin.nodeId.isNotBlank()) try { DataLayer.send(app, origin.nodeId, Paths.APPROVE_REPLY, bytes, 6_000); return true } catch (_: Exception) {}
            for (n in DataLayer.withCapability(app, Paths.CAP_PHONE, 4_000)) {
                try { DataLayer.send(app, n.id, Paths.APPROVE_REPLY, bytes, 6_000); return true } catch (_: Exception) {}
            }
            return false
        }
        suspend fun viaWifi(): Boolean = lan.paired && runCatching { lan.send("approve_reply", ApprovalJson.reply(r), searchMs = 4_000) }.isSuccess
        return if (origin.via == Via.WIFI) viaWifi() || viaDl() else viaDl() || viaWifi()
    }

    /** Full-screen prompt: start the activity, and post a full-screen-intent notification in case Android blocks a background start. */
    @SuppressLint("MissingPermission")
    private fun raise(app: Context, req: ApprovalRequest) {
        val open = Intent(app, ApproveActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        runCatching { app.startActivity(open) }.onFailure { Log.i(TAG, "background start blocked: ${it.message}") }
        buzz(app)
        if (ContextCompat.checkSelfPermission(app, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val pi = PendingIntent.getActivity(app, 7, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_note_lock)
            .setContentTitle("Unlock phone?").setContentText(req.rule.ifBlank { "Relay lock" } + " · tap to answer")
            .setCategory(NotificationCompat.CATEGORY_CALL).setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentIntent(pi).setFullScreenIntent(pi, true).setAutoCancel(true).setOngoing(true)
            .setTimeoutAfter((req.ttlMs).coerceAtMost(Approvals.MAX_TTL_MS)).build()
        NotificationManagerCompat.from(app).notify(NOTIF_ID, n)
    }

    private fun buzz(app: Context) = runCatching {
        val v: Vibrator = if (Build.VERSION.SDK_INT >= 31) app.getSystemService(VibratorManager::class.java).defaultVibrator
        else @Suppress("DEPRECATION") app.getSystemService(Vibrator::class.java)
        v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 260, 140, 260), -1))
    }
}

/** The full-screen "Unlock phone?" prompt. Shows over the watch face; closes itself after the answer. */
class ApproveActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            RelayWearTheme {
                val ui by ApproveHub.ui.collectAsStateWithLifecycle()
                var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                LaunchedEffect(Unit) { while (true) { delay(200); now = System.currentTimeMillis() } }
                val u = ui
                if (u == null) LaunchedEffect(Unit) { finish() }
                else {
                    ApprovePrompt(u, now, onApprove = { ApproveHub.answer(this, true) }, onDeny = { ApproveHub.answer(this, false) })
                    if (u.stage != ApproveUi.Stage.ASK && u.stage != ApproveUi.Stage.SENDING)
                        LaunchedEffect(u.stage) { delay(if (u.stage == ApproveUi.Stage.CLOSED) 300 else 1_600); ApproveHub.dismissed(); finish() }
                }
            }
        }
    }
}
