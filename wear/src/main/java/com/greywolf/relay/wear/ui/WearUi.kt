package com.greywolf.relay.wear.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.draggable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListState
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material.*
import com.greywolf.relay.link.NoteButton
import com.greywolf.relay.link.NoteColors
import com.greywolf.relay.link.Via
import com.greywolf.relay.link.WatchNote
import com.greywolf.relay.wear.LinkStatus
import com.greywolf.relay.wear.PairUi
import com.greywolf.relay.wear.R

/** Relay's look on the wrist: true black, quiet greys, one signal-blue accent, mint for "connected". */
object W {
    val Bg = Color(0xFF000000)
    val Surface = Color(0xFF15171D)
    val Raised = Color(0xFF1D2028)
    val Text = Color(0xFFECEEF3)
    val Sub = Color(0xFFA3A9B6)
    val Muted = Color(0xFF7A8190)
    val Accent = Color(0xFF8AB0FF)
    val AccentInk = Color(0xFF0B1631)
    val AccentSoft = Color(0x268AB0FF)
    val Good = Color(0xFF8FE3B6)
    val Warn = Color(0xFFF0C36A)
    val Bad = Color(0xFFFF8F87)
}

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
private fun inter(w: Int) = Font(R.font.inter, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
val InterW = FontFamily(inter(400), inter(500), inter(600), inter(700))

@Composable
fun RelayWearTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colors = Colors(
            primary = W.Accent, primaryVariant = W.Accent, onPrimary = W.AccentInk,
            secondary = W.Good, onSecondary = W.AccentInk,
            background = W.Bg, onBackground = W.Text, surface = W.Surface, onSurface = W.Text, onSurfaceVariant = W.Sub,
            error = W.Bad, onError = W.AccentInk,
        ),
        typography = Typography(defaultFontFamily = InterW),
        content = content,
    )
}

private fun ago(now: Long, then: Long): String {
    if (then <= 0) return ""
    val s = (now - then) / 1000
    return when {
        s < 45 -> "now"
        s < 3600 -> "${(s + 30) / 60}m"
        s < 86_400 -> "${s / 3600}h"
        else -> "${s / 86_400}d"
    }
}

fun viaColor(v: Via) = if (v == Via.NONE) W.Muted else W.Good

@Composable
fun IconDisc(icon: String, tint: Color, bg: Color, size: Dp = 30.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Icon(Ico.get(icon), null, tint = tint, modifier = Modifier.size(size * 0.55f))
    }
}

@Composable
private fun Screen(state: ScalingLazyListState, content: androidx.wear.compose.foundation.lazy.ScalingLazyListScope.() -> Unit) {
    Scaffold(
        timeText = { TimeText() },
        positionIndicator = { PositionIndicator(scalingLazyListState = state) },
        modifier = Modifier.background(W.Bg),
    ) {
        ScalingLazyColumn(Modifier.fillMaxSize(), state = state, autoCentering = null,
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 34.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally, content = content)
    }
}

// ================================ Home ================================

data class HomeUi(
    val status: LinkStatus,
    val notes: List<WatchNote>,
    val now: Long,
    val version: String,
    val updateLine: String,
    val updateAvailable: Boolean = false,
)

@Composable
fun HomeScreen(
    ui: HomeUi,
    onNote: (WatchNote) -> Unit = {},
    onPair: () -> Unit = {},
    onWifiLink: (Boolean) -> Unit = {},
    onUpdates: () -> Unit = {},
    onClear: () -> Unit = {},
    onOneUse: () -> Unit = {},
    state: ScalingLazyListState = rememberScalingLazyListState(initialCenterItemIndex = 0),
) {
    val s = ui.status
    Screen(state) {
        item { Text("Relay", style = TextStyle(fontFamily = InterW, fontSize = 15.sp, fontWeight = FontWeight(650), color = W.Accent)) }
        item { StatusPill(s) }
        if (ui.notes.isEmpty()) item {
            Text("No notifications yet. Add “Notify watch” to a rule in Relay on your phone.",
                style = MaterialTheme.typography.caption2, color = W.Muted, textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
        }
        ui.notes.take(12).forEach { n -> item(key = n.id) { NoteCard(n, ui.now) { onNote(n) } } }
        if (ui.notes.isNotEmpty()) item {
            CompactChip(onClick = onClear, label = { Text("Clear all", color = W.Sub) }, colors = ChipDefaults.chipColors(backgroundColor = W.Surface))
        }
        item { SectionLabel("Phone lock") }
        item {
            Chip(onClick = onOneUse, modifier = Modifier.fillMaxWidth(),
                label = { Text("One-use PIN", maxLines = 1) },
                secondaryLabel = { Text("Opens your phone's lock once", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                icon = { Icon(Ico.get("lock"), null, Modifier.size(ChipDefaults.IconSize), tint = W.Accent) },
                colors = ChipDefaults.chipColors(backgroundColor = W.Surface))
        }
        item { SectionLabel("Wi-Fi link") }
        if (s.wifiPairedWith.isNotBlank()) item {
            ToggleChip(
                checked = s.wifiLinkOn, onCheckedChange = onWifiLink, modifier = Modifier.fillMaxWidth(),
                label = { Text("Wi-Fi link", maxLines = 1) },
                secondaryLabel = { Text(if (s.wifiLinkOn) (if (s.wifiPausedCharging) "Paused while charging" else if (s.wifiUp) "On · ${s.wifiPairedWith}" else "Waiting for Wi-Fi") else "Off · uses less battery", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                toggleControl = { Icon(ToggleChipDefaults.switchIcon(s.wifiLinkOn), null) },
                colors = ToggleChipDefaults.toggleChipColors(checkedStartBackgroundColor = W.Surface, checkedEndBackgroundColor = W.Surface,
                    uncheckedStartBackgroundColor = W.Surface, uncheckedEndBackgroundColor = W.Surface, checkedToggleControlColor = W.Accent),
            )
        }
        item {
            Chip(onClick = onPair, modifier = Modifier.fillMaxWidth(),
                label = { Text(if (s.wifiPairedWith.isBlank()) "Pair with PIN" else "Pair again", maxLines = 1) },
                secondaryLabel = { Text(if (s.wifiPairedWith.isBlank()) "For when Bluetooth can't reach" else "Paired: ${s.wifiPairedWith}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                icon = { Icon(Ico.get("wifi"), null, Modifier.size(ChipDefaults.IconSize), tint = W.Accent) },
                colors = ChipDefaults.chipColors(backgroundColor = W.Surface))
        }
        item {
            Chip(onClick = onUpdates, modifier = Modifier.fillMaxWidth(),
                label = { Text("Updates", maxLines = 1) },
                secondaryLabel = { Text(ui.updateLine, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (ui.updateAvailable) W.Accent else W.Sub) },
                icon = { Icon(Ico.get("antenna"), null, Modifier.size(ChipDefaults.IconSize), tint = if (ui.updateAvailable) W.Accent else W.Sub) },
                colors = ChipDefaults.chipColors(backgroundColor = W.Surface))
        }
        item { Text("Relay ${ui.version}", style = MaterialTheme.typography.caption3, color = W.Muted, modifier = Modifier.padding(top = 4.dp)) }
    }
}

@Composable
fun StatusPill(s: LinkStatus) {
    Row(
        Modifier.clip(CircleShape).background(W.Surface).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(viaColor(s.via)))
        Spacer(Modifier.width(7.dp))
        Text(
            if (s.connected) s.label + (if (s.phone.isNotBlank()) " · ${s.phone}" else "") else "Not connected",
            style = MaterialTheme.typography.caption2, color = if (s.connected) W.Text else W.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SectionLabel(t: String) {
    Text(t.uppercase(), style = TextStyle(fontFamily = InterW, fontSize = 10.sp, fontWeight = FontWeight(650), letterSpacing = 1.sp, color = W.Muted),
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
}

@Composable
fun NoteCard(n: WatchNote, now: Long, onClick: () -> Unit) {
    val tint = Color(NoteColors.argb(n.color))
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(), backgroundPainter = CardDefaults.cardBackgroundPainter(W.Surface, W.Surface),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconDisc(n.icon, tint, tint.copy(alpha = 0.16f), 26.dp)
            Spacer(Modifier.width(8.dp))
            Text(n.title, style = MaterialTheme.typography.button, color = W.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(4.dp))
            Text(ago(now, n.at), style = MaterialTheme.typography.caption3, color = W.Muted)
        }
        if (n.text.isNotBlank()) Text(n.text, style = MaterialTheme.typography.caption2, color = W.Sub, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 5.dp, start = 34.dp))
    }
}

// ================================ One note ================================

@Composable
fun NoteScreen(n: WatchNote, now: Long, onRun: (NoteButton) -> Unit = {}, onDismiss: () -> Unit = {},
               state: ScalingLazyListState = rememberScalingLazyListState(initialCenterItemIndex = 0)) {
    val tint = Color(NoteColors.argb(n.color))
    Screen(state) {
        item { IconDisc(n.icon, tint, tint.copy(alpha = 0.16f), 32.dp) }
        item { Text(n.title, style = MaterialTheme.typography.title3, color = W.Text, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp)) }
        if (n.text.isNotBlank()) item {
            Text(n.text, style = MaterialTheme.typography.body2, color = W.Sub, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 8.dp))
        }
        item {
            Text(listOfNotNull(n.ruleName.ifBlank { null }, ago(now, n.at).let { if (it == "now") "just now" else "$it ago" }).joinToString(" · "),
                style = MaterialTheme.typography.caption3, color = W.Muted)
        }
        n.buttons.filter { it.kind == NoteButton.RUN }.forEach { b ->
            item {
                Chip(onClick = { onRun(b) }, modifier = Modifier.fillMaxWidth(), label = { Text(b.label, maxLines = 1) },
                    secondaryLabel = { Text("Runs on your phone", maxLines = 1) },
                    icon = { Icon(Ico.get("play"), null, Modifier.size(ChipDefaults.IconSize)) },
                    colors = ChipDefaults.primaryChipColors(backgroundColor = W.Accent, contentColor = W.AccentInk, secondaryContentColor = W.AccentInk.copy(alpha = 0.75f), iconColor = W.AccentInk))
            }
        }
        item {
            Chip(onClick = onDismiss, modifier = Modifier.fillMaxWidth(), label = { Text("Dismiss", maxLines = 1) },
                icon = { Icon(Ico.get("close"), null, Modifier.size(ChipDefaults.IconSize), tint = W.Sub) },
                colors = ChipDefaults.chipColors(backgroundColor = W.Surface))
        }
    }
}

// ================================ Pairing ================================

@Composable
fun PairScreen(ui: PairUi, now: Long, onDone: () -> Unit = {}) {
    Box(Modifier.fillMaxSize().background(W.Bg), contentAlignment = Alignment.Center) {
        when (ui) {
            is PairUi.ShowPin -> {
                val left = ((ui.expiresAt - now) / 1000).coerceAtLeast(0)
                CircularProgressIndicator(progress = (left / 180f).coerceIn(0f, 1f), modifier = Modifier.fillMaxSize().padding(3.dp),
                    startAngle = 290f, endAngle = 250f, indicatorColor = W.Accent, trackColor = W.Raised, strokeWidth = 4.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 22.dp)) {
                    Text("PAIR WITH PHONE", style = TextStyle(fontFamily = InterW, fontSize = 10.sp, fontWeight = FontWeight(650), letterSpacing = 1.2.sp, color = W.Muted))
                    Spacer(Modifier.height(6.dp))
                    Text("${ui.pin.take(3)} ${ui.pin.drop(3)}", style = TextStyle(fontFamily = InterW, fontSize = 38.sp, fontWeight = FontWeight(650),
                        letterSpacing = 1.sp, color = W.Text), maxLines = 1)
                    Spacer(Modifier.height(6.dp))
                    Text("In Relay on your phone:\nSettings › Watch › Pair with PIN", style = MaterialTheme.typography.caption3, color = W.Sub, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(5.dp))
                    Text(if (ui.wrongTries > 0) "Wrong PIN tried ${ui.wrongTries}×" else "${left / 60}:${"%02d".format(left % 60)}" + if (ui.address.isNotBlank()) "  ·  ${ui.address}" else "",
                        style = MaterialTheme.typography.caption3, color = if (ui.wrongTries > 0) W.Warn else W.Muted, maxLines = 1)
                }
            }
            PairUi.WaitingForWifi, PairUi.Off -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                CircularProgressIndicator(indicatorColor = W.Accent, trackColor = W.Raised, modifier = Modifier.size(34.dp), strokeWidth = 3.dp)
                Spacer(Modifier.height(10.dp))
                Text("Turning on Wi-Fi…", style = MaterialTheme.typography.title3, color = W.Text)
                Text("The watch and phone need the same Wi-Fi network.", style = MaterialTheme.typography.caption3, color = W.Muted, textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp))
            }
            is PairUi.Paired -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(22.dp)) {
                IconDisc("check", W.AccentInk, W.Good, 38.dp)
                Spacer(Modifier.height(10.dp))
                Text("Paired", style = MaterialTheme.typography.title2, color = W.Text)
                Text("with ${ui.phone}. The Wi-Fi link is on.", style = MaterialTheme.typography.caption2, color = W.Sub, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp))
                Spacer(Modifier.height(10.dp))
                CompactChip(onClick = onDone, label = { Text("Done") }, colors = ChipDefaults.primaryChipColors(backgroundColor = W.Accent, contentColor = W.AccentInk))
            }
            is PairUi.Failed -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                IconDisc("warn", W.Warn, W.Warn.copy(alpha = 0.15f), 40.dp)
                Spacer(Modifier.height(8.dp))
                Text(ui.message, style = MaterialTheme.typography.caption2, color = W.Sub, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                CompactChip(onClick = onDone, label = { Text("Close") }, colors = ChipDefaults.chipColors(backgroundColor = W.Surface))
            }
        }
    }
}

// ================================ Updates ================================

/** Whether Relay may install its own updates on this watch. */
enum class InstallPerm { GRANTED, CAN_ASK, HIDDEN }

@Composable
fun UpdatesScreen(version: String, status: String, button: String?, onPrimary: () -> Unit, perm: InstallPerm,
                  state: ScalingLazyListState = rememberScalingLazyListState(initialCenterItemIndex = 0)) {
    Screen(state) {
        item { IconDisc("antenna", W.Accent, W.AccentSoft, 32.dp) }
        item { Text("Relay $version", style = MaterialTheme.typography.title3, color = W.Text) }
        item { Text(status, style = MaterialTheme.typography.caption2, color = W.Sub, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 18.dp)) }
        if (button != null) item {
            Chip(onClick = onPrimary, modifier = Modifier.fillMaxWidth(), label = { Text(button, maxLines = 1) },
                colors = ChipDefaults.primaryChipColors(backgroundColor = W.Accent, contentColor = W.AccentInk))
        }
        when (perm) {
            InstallPerm.GRANTED -> {}
            InstallPerm.CAN_ASK -> item {
                Text("First install asks once: turn on “Allow from this source”, then come back.",
                    style = MaterialTheme.typography.caption3, color = W.Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            }
            InstallPerm.HIDDEN -> item {
                Text("This watch hides “Install unknown apps”, so update with Universal Installer: on your phone send the new APK with Quick Drop, then type its PIN in Universal Installer here.",
                    style = MaterialTheme.typography.caption3, color = W.Muted, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            }
        }
        item {
            Text("Updates come over the watch's Wi-Fi or its phone connection.", style = MaterialTheme.typography.caption3, color = W.Muted,
                textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 12.dp))
        }
    }
}

@Composable
fun RoundBox(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.clip(CircleShape).background(W.Bg), content = content)


// ================================ Approve on watch ================================

/** The "Unlock phone?" prompt's state. */
data class ApproveUi(
    val rule: String,
    val phone: String,
    val deadline: Long,
    /** "Watch and PIN": the phone still wants its PIN after this. */
    val needsPin: Boolean = false,
    val stage: Stage = Stage.ASK,
) {
    enum class Stage { ASK, SENDING, APPROVED, DENIED, NO_PHONE, EXPIRED, CLOSED }
}

@Composable
fun ApprovePrompt(ui: ApproveUi, now: Long, onApprove: () -> Unit = {}, onDeny: () -> Unit = {}, startFraction: Float = 0f) {
    Box(Modifier.fillMaxSize().background(W.Bg), contentAlignment = Alignment.Center) {
        when (ui.stage) {
            ApproveUi.Stage.ASK, ApproveUi.Stage.SENDING -> {
                val left = ((ui.deadline - now) / 1000f).coerceAtLeast(0f)
                CircularProgressIndicator(progress = (left / 60f).coerceIn(0f, 1f), modifier = Modifier.fillMaxSize().padding(3.dp),
                    startAngle = 290f, endAngle = 250f, indicatorColor = W.Accent, trackColor = W.Raised, strokeWidth = 4.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 20.dp)) {
                    IconDisc("lock", W.Accent, W.AccentSoft, 30.dp)
                    Spacer(Modifier.height(6.dp))
                    Text("Unlock phone?", style = TextStyle(fontFamily = InterW, fontSize = 19.sp, fontWeight = FontWeight(650), color = W.Text), maxLines = 1)
                    Text(if (ui.needsPin) "Then your PIN on the phone" else listOf(ui.rule.ifBlank { "Relay lock" }, ui.phone).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.caption3, color = W.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp, start = 8.dp, end = 8.dp))
                    Spacer(Modifier.height(10.dp))
                    if (ui.stage == ApproveUi.Stage.SENDING) {
                        CircularProgressIndicator(indicatorColor = W.Accent, trackColor = W.Raised, modifier = Modifier.size(30.dp), strokeWidth = 3.dp)
                        Text("Sending…", style = MaterialTheme.typography.caption2, color = W.Sub, modifier = Modifier.padding(top = 6.dp))
                    } else {
                        SwipeToApprove(onApprove, startFraction)
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Button(onClick = onDeny, modifier = Modifier.size(34.dp),
                                colors = ButtonDefaults.buttonColors(backgroundColor = W.Bad.copy(alpha = 0.16f), contentColor = W.Bad)) {
                                Icon(Ico.get("close"), "Deny", Modifier.size(16.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Deny", style = MaterialTheme.typography.caption3, color = W.Muted)
                        }
                    }
                }
            }
            else -> {
                val (icon, tint, bg, title, sub) = when (ui.stage) {
                    ApproveUi.Stage.APPROVED -> Five("check", W.AccentInk, W.Good, "Approved", if (ui.needsPin) "Now enter your PIN on the phone." else "Your phone is unlocking.")
                    ApproveUi.Stage.DENIED -> Five("close", W.Bad, W.Bad.copy(alpha = 0.16f), "Denied", "The phone stays locked.")
                    ApproveUi.Stage.NO_PHONE -> Five("warn", W.Warn, W.Warn.copy(alpha = 0.15f), "Phone not reachable", "Use the PIN on the phone.")
                    ApproveUi.Stage.EXPIRED -> Five("clock", W.Sub, W.Raised, "Request expired", "Ask again from the phone.")
                    else -> Five("check", W.Sub, W.Raised, "Closed", "Unlocked another way.")
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    IconDisc(icon, tint, bg, 40.dp)
                    Spacer(Modifier.height(10.dp))
                    Text(title, style = MaterialTheme.typography.title3, color = W.Text, textAlign = TextAlign.Center)
                    Text(sub, style = MaterialTheme.typography.caption2, color = W.Sub, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 3.dp))
                }
            }
        }
    }
}

private data class Five(val a: String, val b: Color, val c: Color, val d: String, val e: String)

/** Approve needs a deliberate swipe to the right end, so a brushed screen can't unlock the phone. */
@Composable
fun SwipeToApprove(onApprove: () -> Unit, startFraction: Float = 0f) {
    val trackW = 156.dp; val thumb = 40.dp; val pad = 3.dp
    val density = androidx.compose.ui.platform.LocalDensity.current
    val maxPx = with(density) { (trackW - thumb - pad * 2).toPx() }
    val x = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(startFraction * maxPx) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var done by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val frac = (x.value / maxPx).coerceIn(0f, 1f)
    Box(
        Modifier.size(trackW, thumb + pad * 2).clip(CircleShape).background(W.Surface)
            .border(1.dp, W.Accent.copy(alpha = 0.25f + 0.5f * frac), CircleShape)
            .draggable(
                orientation = androidx.compose.foundation.gestures.Orientation.Horizontal,
                state = androidx.compose.foundation.gestures.rememberDraggableState { d -> if (!done) scope.launch { x.snapTo((x.value + d).coerceIn(0f, maxPx)) } },
                onDragStopped = {
                    if (x.value >= maxPx * 0.88f) { done = true; x.animateTo(maxPx); onApprove() }
                    else x.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.7f))
                },
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text("Swipe to approve", style = MaterialTheme.typography.caption2, color = W.Sub.copy(alpha = 1f - frac), maxLines = 1,
            modifier = Modifier.fillMaxWidth().padding(start = thumb + 6.dp), textAlign = TextAlign.Center)
        Box(Modifier.padding(start = pad).offset { androidx.compose.ui.unit.IntOffset(x.value.toInt(), 0) }.size(thumb).clip(CircleShape).background(W.Accent),
            contentAlignment = Alignment.Center) {
            Icon(Ico.get(if (done) "check" else "chevron"), "Approve", tint = W.AccentInk, modifier = Modifier.size(20.dp))
        }
    }
}


// ================================ One-use PIN ================================

private fun clockText(at: Long): String =
    java.time.Instant.ofEpochMilli(at).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"))

private fun ttlLabel(ms: Long) = when {
    ms < 3_600_000L -> "${ms / 60_000} min"
    ms < 86_400_000L -> "${ms / 3_600_000L} h"
    else -> "1 day"
}

/** Make a one-use PIN for the phone's Relay lock: pick how long it lasts, make it, read it off once the phone has it. */
@Composable
fun OneUseScreen(ui: com.greywolf.relay.wear.OneUseUi, ttlChoices: List<Long>, ttl: Long, onTtl: (Long) -> Unit, onMake: () -> Unit, onDone: () -> Unit,
                 state: ScalingLazyListState = rememberScalingLazyListState(initialCenterItemIndex = 0)) {
    when (ui) {
        com.greywolf.relay.wear.OneUseUi.Idle -> Screen(state) {
            item { IconDisc("lock", W.Accent, W.AccentSoft, 32.dp) }
            item { Text("One-use PIN", style = MaterialTheme.typography.title3, color = W.Text) }
            item {
                Text("Opens your phone's Relay lock once, then stops working.", style = MaterialTheme.typography.caption2, color = W.Sub,
                    textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 14.dp))
            }
            item { SectionLabel("Lasts") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ttlChoices.forEach { t ->
                        val on = t == ttl
                        CompactChip(onClick = { onTtl(t) }, label = { Text(ttlLabel(t), color = if (on) W.AccentInk else W.Sub, maxLines = 1) },
                            colors = ChipDefaults.chipColors(backgroundColor = if (on) W.Accent else W.Surface))
                    }
                }
            }
            item {
                Chip(onClick = onMake, modifier = Modifier.fillMaxWidth().padding(top = 4.dp), label = { Text("Make PIN", maxLines = 1) },
                    icon = { Icon(Ico.get("lock"), null, Modifier.size(ChipDefaults.IconSize)) },
                    colors = ChipDefaults.primaryChipColors(backgroundColor = W.Accent, contentColor = W.AccentInk, iconColor = W.AccentInk))
            }
        }
        com.greywolf.relay.wear.OneUseUi.Sending -> Box(Modifier.fillMaxSize().background(W.Bg), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                CircularProgressIndicator(indicatorColor = W.Accent, trackColor = W.Raised, modifier = Modifier.size(34.dp), strokeWidth = 3.dp)
                Spacer(Modifier.height(10.dp))
                Text("Sending to phone…", style = MaterialTheme.typography.title3, color = W.Text)
            }
        }
        is com.greywolf.relay.wear.OneUseUi.Ready -> Box(Modifier.fillMaxSize().background(W.Bg), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 20.dp)) {
                Text("ONE-USE PIN", style = TextStyle(fontFamily = InterW, fontSize = 10.sp, fontWeight = FontWeight(650), letterSpacing = 1.2.sp, color = W.Muted))
                Spacer(Modifier.height(4.dp))
                Text("${ui.pin.take(3)} ${ui.pin.drop(3)}", style = TextStyle(fontFamily = InterW, fontSize = 38.sp, fontWeight = FontWeight(650),
                    letterSpacing = 1.sp, color = W.Text), maxLines = 1)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ico.get("check"), null, tint = W.Good, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Saved on ${ui.phone.ifBlank { "your phone" }}", style = MaterialTheme.typography.caption3, color = W.Good, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("Works once · until ${clockText(ui.expiresAt)}", style = MaterialTheme.typography.caption3, color = W.Sub, modifier = Modifier.padding(top = 2.dp))
                Spacer(Modifier.height(8.dp))
                CompactChip(onClick = onDone, label = { Text("Done") }, colors = ChipDefaults.primaryChipColors(backgroundColor = W.Accent, contentColor = W.AccentInk))
            }
        }
        is com.greywolf.relay.wear.OneUseUi.Failed -> Box(Modifier.fillMaxSize().background(W.Bg), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                IconDisc("warn", W.Warn, W.Warn.copy(alpha = 0.15f), 38.dp)
                Spacer(Modifier.height(8.dp))
                Text(ui.message, style = MaterialTheme.typography.caption2, color = W.Sub, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                CompactChip(onClick = onMake, label = { Text("Try again") }, colors = ChipDefaults.primaryChipColors(backgroundColor = W.Accent, contentColor = W.AccentInk))
            }
        }
    }
}
