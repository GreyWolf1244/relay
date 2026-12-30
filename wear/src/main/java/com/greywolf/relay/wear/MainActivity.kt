package com.greywolf.relay.wear

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import com.greywolf.relay.link.NoteButton
import com.greywolf.relay.link.RunRule
import com.greywolf.relay.link.Via
import com.greywolf.relay.wear.ui.*
import com.greywolf.uplink.Uplink
import com.greywolf.uplink.UplinkMachine
import com.greywolf.uplink.UplinkState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val askNotifs = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WatchHub.init(this)
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            askNotifs.launch(Manifest.permission.POST_NOTIFICATIONS)
        lifecycleScope.launch { WatchHub.refresh(this@MainActivity); PhoneLink.hello(this@MainActivity) }
        val openNote = intent?.getStringExtra("note")
        setContent { RelayWearTheme { WearRoot(this, openNote) } }
    }
}

@Composable
private fun WearRoot(act: ComponentActivity, openNote: String?) {
    val nav = rememberSwipeDismissableNavController()
    val status by WatchHub.status.collectAsStateWithLifecycle()
    val notes by WatchHub.notes.collectAsStateWithLifecycle()
    val pair by WatchHub.pair.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var up by remember { mutableStateOf(Uplink.state) }
    DisposableEffect(Unit) {
        val l: (UplinkState) -> Unit = { up = it }
        Uplink.addListener(l)
        onDispose { Uplink.removeListener(l) }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { act.lifecycleScope.launch { WatchHub.refresh(act) } }
    LaunchedEffect(Unit) {
        while (true) { delay(1_000); now = System.currentTimeMillis(); if (now / 1000 % 30 == 0L) WatchHub.refresh(act) }
    }
    LaunchedEffect(openNote) { if (openNote != null && notes.any { it.id == openNote }) nav.navigate("note/$openNote") }

    SwipeDismissableNavHost(nav, startDestination = "home") {
        composable("home") {
            HomeScreen(
                HomeUi(status, notes, now, BuildConfig.VERSION_NAME, updateLine(up, now), up.hasUpdate),
                onNote = { nav.navigate("note/${it.id}") },
                onPair = { LanService.start(act, pairing = true); nav.navigate("pair") },
                onWifiLink = { on ->
                    Prefs.setWifiLink(act, on)
                    if (on) LanService.start(act, pairing = false) else LanService.stop(act)
                    WatchHub.updateStatus { it.copy(wifiLinkOn = on) }
                },
                onUpdates = { nav.navigate("updates") },
                onClear = { WatchHub.clear() },
                onOneUse = { OneUseHub.reset(); nav.navigate("oneuse") },
            )
        }
        composable("note/{id}") { e ->
            val n = notes.firstOrNull { it.id == e.arguments?.getString("id") }
            if (n == null) LaunchedEffect(Unit) { nav.popBackStack() } else NoteScreen(n, now,
                onRun = { b: NoteButton ->
                    act.lifecycleScope.launch {
                        val via = PhoneLink.runRule(act, RunRule(b.ruleId, n.id))
                        android.widget.Toast.makeText(act, if (via == Via.NONE) "Phone not reachable" else "Sent to your phone", android.widget.Toast.LENGTH_SHORT).show()
                    }
                },
                onDismiss = { Notifier.cancel(act, n.id); WatchHub.remove(n.id); nav.popBackStack() })
        }
        composable("pair") {
            DisposableEffect(Unit) { onDispose { LanService.stopPairing(act) } }
            PairScreen(pair, now, onDone = { WatchHub.setPair(PairUi.Off); nav.popBackStack() })
        }
        composable("oneuse") {
            val ou by OneUseHub.ui.collectAsStateWithLifecycle()
            var ttl by remember { mutableLongStateOf(ONE_USE_TTLS[1]) }
            // the PIN is forgotten when you leave this screen
            DisposableEffect(Unit) { onDispose { OneUseHub.reset() } }
            OneUseScreen(ou, ONE_USE_TTLS, ttl, { ttl = it }, onMake = { act.lifecycleScope.launch { OneUseHub.make(act, ttl) } },
                onDone = { OneUseHub.reset(); nav.popBackStack() })
        }
        composable("updates") {
            val a = UplinkMachine.primary(up)
            UpdatesScreen(BuildConfig.VERSION_NAME, UplinkMachine.status(up, "Relay", now),
                if (a == UplinkMachine.Action.NONE) null else UplinkMachine.label(up, a), { Uplink.primary(act) }, installPerm(act))
        }
    }
}

/** Can Relay install its own updates here, and if not, does this watch even have the screen to allow it? */
private fun installPerm(act: ComponentActivity): InstallPerm {
    if (Uplink.canInstallPackages()) return InstallPerm.GRANTED
    val i = android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:${act.packageName}"))
    return if (i.resolveActivity(act.packageManager) != null) InstallPerm.CAN_ASK else InstallPerm.HIDDEN
}

private fun updateLine(s: UplinkState, now: Long): String = when (s) {
    is UplinkState.Available -> "${s.release.versionName} is ready"
    is UplinkState.Ready, is UplinkState.NeedsPermission -> "Ready to install"
    is UplinkState.Downloading -> "Downloading…"
    is UplinkState.UpToDate -> "Up to date"
    else -> "Check for a new version"
}

/** How long a watch-made one-use PIN lasts: 10 min, 1 h, 1 day. */
private val ONE_USE_TTLS = listOf(10 * 60_000L, 3_600_000L, 24 * 3_600_000L)
