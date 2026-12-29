package com.greywolf.relay.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.greywolf.relay.core.Fmt
import com.greywolf.relay.engine.WatchState
import com.greywolf.relay.link.LanPeer
import com.greywolf.relay.link.LinkError
import com.greywolf.relay.link.Via
import com.greywolf.relay.ui.components.*
import com.greywolf.relay.ui.theme.*

/** One line for Settings: "Galaxy Watch4 · Bluetooth". */
fun watchSummary(w: WatchState): String = when {
    w.via != Via.NONE -> "${w.watchName} · ${linkName(w.via)}"
    w.otherWatches.isNotEmpty() && w.wifiPairedWith.isBlank() -> "Install Relay on ${w.otherWatches.first().name}"
    w.wifiPairedWith.isNotBlank() -> "${w.wifiPairedWith} · not reachable right now"
    else -> "Pair your watch: Bluetooth or a PIN over Wi-Fi"
}

fun linkName(v: Via) = when (v) {
    Via.BLUETOOTH -> "Bluetooth"
    Via.CLOUD -> "Wi-Fi / cloud"
    Via.WIFI -> "Wi-Fi (direct)"
    Via.NONE -> "not connected"
}

@Composable
fun WatchScreen(
    w: WatchState,
    now: Long,
    onBack: () -> Unit,
    onPair: () -> Unit,
    onTest: () -> Unit,
    onUnpair: () -> Unit,
    onRetry: () -> Unit,
    onClearQueue: () -> Unit,
    testResult: String? = null,
    testing: Boolean = false,
) {
    Column(Modifier.fillMaxSize()) {
        TopBar("Watch", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp)) {
            item { Hero(w, onTest, testResult, testing) }
            item {
                SectionLabel("How Relay reaches it", Modifier.padding(top = 18.dp))
                RCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                    val dl = w.dlWatches.firstOrNull()
                    LinkRow(
                        "bluetooth", "Bluetooth or cloud",
                        when {
                            dl != null -> "${dl.name} · ${if (dl.nearby) "nearby, over Bluetooth" else "away, over Wi-Fi / cloud"}"
                            w.otherWatches.isNotEmpty() -> "${w.otherWatches.first().name} is connected, but Relay isn't installed on it yet"
                            else -> "Works when the watch is paired to this phone in Galaxy Wearable"
                        },
                        inUse = w.via == Via.BLUETOOTH || w.via == Via.CLOUD, warn = dl == null && w.otherWatches.isNotEmpty(),
                    )
                    Divider(Modifier.padding(start = 66.dp))
                    LinkRow(
                        "wifi", "Wi-Fi (PIN pairing)",
                        when {
                            w.wifiPairedWith.isBlank() -> "Not paired · for when the watch is paired to another phone"
                            w.wifiReachable -> "Paired with ${w.wifiPairedWith} · answering"
                            w.wifiLastSeen > 0 -> "Paired with ${w.wifiPairedWith} · seen ${Fmt.ago(now, w.wifiLastSeen)}"
                            else -> "Paired with ${w.wifiPairedWith}"
                        },
                        inUse = w.via == Via.WIFI, warn = false,
                    )
                }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Btn(if (w.wifiPairedWith.isBlank()) "Pair with PIN" else "Pair again", onPair, icon = "wifi",
                        kind = if (w.wifiPairedWith.isBlank()) BtnKind.Tonal else BtnKind.Ghost, height = 42.dp)
                    if (w.wifiPairedWith.isNotBlank()) Btn("Unpair Wi-Fi", onUnpair, kind = BtnKind.Ghost, height = 42.dp)
                }
            }
            if (w.queued > 0) item {
                SectionLabel("Waiting to send", Modifier.padding(top = 18.dp))
                RCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile("hourglass", tint = C.Warn, bg = C.WarnSoft)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("${w.queued} notification${if (w.queued == 1) "" else "s"} queued", style = T.bodyStrong)
                            Text("The watch wasn't reachable. Relay keeps trying for up to 6 hours, and right away when the watch reconnects.",
                                style = T.small, color = C.Muted, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                    Row(Modifier.padding(top = 10.dp, start = 50.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Btn("Retry now", onRetry, kind = BtnKind.Tonal, height = 38.dp)
                        Btn("Clear", onClearQueue, kind = BtnKind.Ghost, height = 38.dp)
                    }
                }
            }
            item {
                SectionLabel("Relay on the watch", Modifier.padding(top = 18.dp))
                RCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile("antenna", tint = if (w.watchOutOfDate) C.Accent else C.Sub, bg = if (w.watchOutOfDate) C.AccentSoft else C.Raised)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (w.watchVersionName.isBlank()) "Watch app version unknown" else "Watch app ${w.watchVersionName}", style = T.bodyStrong)
                            Text(
                                when {
                                    w.watchOutOfDate -> "${w.latestWatchName} is out"
                                    w.watchVersionName.isBlank() -> "Open Relay on the watch once so it can say hello"
                                    w.latestWatchCode > 0 -> "Up to date"
                                    else -> "Updates arrive on the watch through Uplink"
                                }, style = T.small, color = if (w.watchOutOfDate) C.Accent else C.Muted, modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        if (w.watchOutOfDate) Chip("Update", Tone.Accent)
                    }
                    if (w.watchOutOfDate) {
                        Text(
                            "On the watch: Relay › Updates › Download, then Install. If the watch can't install apps itself, update with Universal Installer: get the new APK below, open it in Universal Installer › Quick Drop, and type the PIN it shows into Universal Installer on the watch.",
                            style = T.small, color = C.Sub, modifier = Modifier.padding(start = 50.dp, top = 10.dp),
                        )
                        if (w.latestWatchApkId.isNotBlank()) {
                            val ctx = androidx.compose.ui.platform.LocalContext.current
                            Btn("Get Relay Watch ${w.latestWatchName} APK", {
                                runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse("https://drive.google.com/file/d/${w.latestWatchApkId}/view")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            }, Modifier.padding(start = 50.dp, top = 10.dp), kind = BtnKind.Tonal, icon = "down", height = 38.dp)
                        }
                    }
                }
            }
            item {
                Text(
                    "Bluetooth and cloud use Google's Wear OS link, so they reach the watch only when it's paired to this phone. The Wi-Fi link talks to the watch directly on the same network, even if it's paired to someone else's phone, and is end-to-end encrypted with the key from the PIN.",
                    style = T.small, color = C.Muted, modifier = Modifier.padding(top = 18.dp, start = 4.dp, end = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun Hero(w: WatchState, onTest: () -> Unit, result: String?, testing: Boolean) {
    RCard(Modifier.fillMaxWidth(), padding = PaddingValues(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile("watch", size = 52.dp, tint = if (w.via != Via.NONE) C.Accent else C.Muted, bg = if (w.via != Via.NONE) C.AccentSoft else C.Raised)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(w.watchName.ifBlank { if (w.otherWatches.isNotEmpty()) w.otherWatches.first().name else "No watch yet" }, style = T.title,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(if (w.via != Via.NONE) C.Good else C.Faint))
                    Spacer(Modifier.width(7.dp))
                    Text(
                        when {
                            w.checking && w.checkedAt == 0L -> "Looking for your watch…"
                            w.via != Via.NONE -> "Connected · ${linkName(w.via)}"
                            w.otherWatches.isNotEmpty() && w.wifiPairedWith.isBlank() -> "Relay isn't on the watch yet"
                            w.anyWatch -> "Not reachable right now"
                            else -> "Not paired"
                        }, style = T.small, color = C.Sub,
                    )
                }
            }
        }
        Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Btn(if (testing) "Sending…" else "Send test", onTest, icon = "bell", height = 42.dp, enabled = !testing)
            if (result != null) Text(result, style = T.small, color = if (result.startsWith("✓")) C.Good else if (result.startsWith("…")) C.Sub else C.Warn,
                modifier = Modifier.padding(start = 12.dp).weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun LinkRow(icon: String, title: String, sub: String, inUse: Boolean, warn: Boolean) {
    ListRow(title, sub, icon, trailing = {
        if (inUse) Chip("In use", Tone.Good) else if (warn) Chip("Install", Tone.Warn) else null
    })
}

// ============================ Pair with PIN (bottom sheet) ============================

sealed interface PairStep {
    data object Searching : PairStep
    data class Found(val peers: List<LanPeer>) : PairStep
    data class EnterPin(val peer: LanPeer, val error: String? = null) : PairStep
    data class Pairing(val peer: LanPeer) : PairStep
    data class Done(val watch: String) : PairStep
}

@Composable
fun PairSheet(
    find: ((List<LanPeer>) -> Unit) -> Unit,
    pair: (LanPeer, String, (Result<String>) -> Unit) -> Unit,
    onClose: () -> Unit,
    initial: PairStep = PairStep.Searching,
    initialPin: String = "",
) {
    var step by remember { mutableStateOf(initial) }
    var pin by remember { mutableStateOf(initialPin) }
    var manual by remember { mutableStateOf("") }
    val search = { step = PairStep.Searching; find { found -> step = if (found.size == 1) PairStep.EnterPin(found.first()) else PairStep.Found(found) } }
    LaunchedEffect(Unit) { if (initial == PairStep.Searching) search() }
    val submit: (LanPeer) -> Unit = { peer ->
        step = PairStep.Pairing(peer)
        pair(peer, pin) { r ->
            step = r.fold({ PairStep.Done(it) }, { e ->
                pin = ""
                PairStep.EnterPin(peer, when ((e as? LinkError)?.code) {
                    LinkError.WRONG_PIN -> "That PIN doesn't match. Check the watch and try again."
                    LinkError.LOCKED -> "Too many tries. The watch made a new PIN."
                    else -> "Couldn't reach the watch: ${e.message ?: "no answer"}"
                })
            })
        }
    }

    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
        Text("Pair with PIN", style = T.h1)
        Text("On the watch open Relay › Pair with PIN. Keep both on the same Wi-Fi.", style = T.small, color = C.Muted,
            modifier = Modifier.padding(top = 4.dp, bottom = 18.dp))
        when (val s = step) {
            PairStep.Searching -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 14.dp)) {
                CircularProgressIndicator(Modifier.size(22.dp), color = C.Accent, strokeWidth = 2.5.dp, trackColor = C.Raised)
                Spacer(Modifier.width(14.dp))
                Text("Looking for your watch on this Wi-Fi…", style = T.body, color = C.Sub)
            }
            is PairStep.Found -> {
                if (s.peers.isEmpty()) {
                    RCard(Modifier.fillMaxWidth(), color = C.Raised, border = C.Line) {
                        Text("No watch showing a PIN on this network", style = T.bodyStrong)
                        Text("Check the watch is on the PIN screen and on the same Wi-Fi as this phone. Some routers hide devices from each other: then type the address the watch shows under the PIN.",
                            style = T.small, color = C.Muted, modifier = Modifier.padding(top = 4.dp))
                    }
                    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Field(manual, { manual = it.filter { c -> c.isDigit() || c == '.' || c == ':' }.take(21) }, Modifier.weight(1f),
                            placeholder = "192.168.1.23:40123", keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri))
                        Spacer(Modifier.width(10.dp))
                        Btn("Use", {
                            val h = manual.substringBefore(":"); val p = manual.substringAfter(":", "").toIntOrNull()
                            if (h.isNotBlank() && p != null) step = PairStep.EnterPin(LanPeer("manual", h, p, mapOf("role" to "watch", "name" to "Watch at $h")))
                        }, kind = BtnKind.Tonal, height = 46.dp, enabled = manual.contains(":"))
                    }
                    Btn("Search again", { search() }, Modifier.padding(top = 10.dp), kind = BtnKind.Ghost, height = 40.dp)
                } else {
                    RCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                        s.peers.forEachIndexed { i, p ->
                            if (i > 0) Divider(Modifier.padding(start = 66.dp))
                            ListRow(p.name, p.host, "watch", onClick = { step = PairStep.EnterPin(p) })
                        }
                    }
                }
            }
            is PairStep.EnterPin -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile("watch", tint = C.Accent, bg = C.AccentSoft)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.peer.name, style = T.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Type the 6 digits on the watch", style = T.small, color = C.Muted)
                    }
                }
                Spacer(Modifier.height(16.dp))
                PinBoxes(pin, { pin = it }) { if (it.length == 6) submit(s.peer) }
                if (s.error != null) Text(s.error, style = T.small, color = C.Bad, modifier = Modifier.padding(top = 10.dp))
                Btn("Pair", { submit(s.peer) }, Modifier.fillMaxWidth().padding(top = 18.dp), enabled = pin.length == 6, height = 48.dp)
            }
            is PairStep.Pairing -> Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 14.dp)) {
                CircularProgressIndicator(Modifier.size(22.dp), color = C.Accent, strokeWidth = 2.5.dp, trackColor = C.Raised)
                Spacer(Modifier.width(14.dp))
                Text("Pairing with ${s.peer.name}…", style = T.body, color = C.Sub)
            }
            is PairStep.Done -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile("check", tint = C.AccentInk, bg = C.Good)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Paired with ${s.watch}", style = T.bodyStrong)
                        Text("Relay can now reach it over Wi-Fi too.", style = T.small, color = C.Muted)
                    }
                }
                Btn("Done", onClose, Modifier.fillMaxWidth().padding(top = 18.dp), height = 48.dp)
            }
        }
    }
}

/** Six digit boxes over one hidden number field. */
@Composable
fun PinBoxes(value: String, onChange: (String) -> Unit, onFull: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    BasicTextField(
        value, { s -> val d = s.filter { it.isDigit() }.take(6); onChange(d); if (d.length == 6 && value.length < 6) onFull(d) },
        modifier = Modifier.fillMaxWidth().focusRequester(focus),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        decorationBox = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (0 until 6).forEach { i ->
                    val c = value.getOrNull(i)
                    val active = i == value.length
                    Box(
                        Modifier.weight(1f).height(58.dp).clip(RoundedCornerShape(14.dp)).background(C.Raised)
                            .border(if (active) 1.5.dp else 1.dp, if (active) C.Accent else C.Line, RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(c?.toString() ?: "", style = T.h1.copy(fontSize = 26.sp), textAlign = TextAlign.Center)
                    }
                    if (i == 2) Spacer(Modifier.width(6.dp))
                }
            }
        },
    )
}

