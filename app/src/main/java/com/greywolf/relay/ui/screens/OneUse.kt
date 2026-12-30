package com.greywolf.relay.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.greywolf.relay.core.OneUse
import com.greywolf.relay.core.OneUsePin
import com.greywolf.relay.ui.components.*
import com.greywolf.relay.ui.theme.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One line for Settings: "2 active · works once each". */
fun oneUseSummary(l: List<OneUsePin>, now: Long): String = OneUse.active(l, now).size.let { n ->
    if (n == 0) "A PIN that opens your lock once" else "$n active · each works once"
}

private fun expiryLabel(ms: Long) = when (ms) {
    0L -> "Until used"
    3_600_000L -> "1 hour"
    24 * 3_600_000L -> "1 day"
    7 * 24 * 3_600_000L -> "1 week"
    else -> "${ms / 60_000} min"
}

fun untilText(now: Long, at: Long): String {
    if (at == 0L) return "until used"
    val z = ZoneId.systemDefault()
    val t = Instant.ofEpochMilli(at).atZone(z)
    val today = Instant.ofEpochMilli(now).atZone(z).toLocalDate()
    return when (t.toLocalDate()) {
        today -> "until " + t.format(DateTimeFormatter.ofPattern("h:mm a"))
        today.plusDays(1) -> "until tomorrow " + t.format(DateTimeFormatter.ofPattern("h:mm a"))
        else -> "until " + t.format(DateTimeFormatter.ofPattern("MMM d, h:mm a"))
    }
}

/**
 * Settings › One-use PINs: PINs that open any Relay lock once, then stop working. Set one here (type it or let
 * Relay pick), or make one on the watch (Relay › One-use PIN). Only a salted hash is kept, so a PIN is shown once.
 */
@Composable
fun OneUseScreen(
    pins: List<OneUsePin>,
    now: Long,
    onBack: () -> Unit,
    onSave: (pin: String, label: String, ttlMs: Long) -> Unit,
    onRevoke: (String) -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var ttl by remember { mutableLongStateOf(3_600_000L) }
    var saved by remember { mutableStateOf<String?>(null) }
    val live = OneUse.active(pins, now).sortedByDescending { it.createdAt }
    val full = live.size >= OneUse.MAX_ACTIVE
    val pinOk = OneUse.validPin(pin)
    val weak = pinOk && OneUse.weak(pin)

    Column(Modifier.fillMaxSize()) {
        TopBar("One-use PINs", onBack)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp)) {
            item {
                Text("A one-use PIN opens any Relay lock once, then stops working. Handy for letting someone in without sharing your real PIN. You can also make one on your watch: Relay › One-use PIN.",
                    style = T.small, color = C.Sub, modifier = Modifier.padding(bottom = 16.dp))
            }
            item {
                SectionLabel("Active")
                RCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                    if (live.isEmpty()) Text("None right now.", style = T.small, color = C.Muted, modifier = Modifier.padding(16.dp))
                    live.forEachIndexed { i, p ->
                        if (i > 0) Divider(Modifier.padding(start = 66.dp))
                        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconTile(if (p.from == OneUsePin.WATCH) "watch" else "lock", size = 36.dp, tint = C.Accent, bg = C.AccentSoft)
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(p.label.ifBlank { "${p.len}-digit PIN" }, style = T.bodyStrong)
                                Text((if (p.from == OneUsePin.WATCH) "Made on your watch" else "Set on this phone") + " · " + untilText(now, p.expiresAt),
                                    style = T.small, color = C.Muted, modifier = Modifier.padding(top = 2.dp))
                            }
                            IconBtn("close", { onRevoke(p.id) }, desc = "Remove")
                        }
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
            item {
                SectionLabel("New one-use PIN")
                RCard(Modifier.fillMaxWidth()) {
                    if (saved != null) {
                        Text("Saved. Give this PIN to whoever needs in; it works once.", style = T.small, color = C.Good)
                        Text("${saved!!.take(3)} ${saved!!.drop(3)}", style = T.display.copy(fontSize = 34.sp, fontWeight = FontWeight(650), letterSpacing = 2.sp),
                            modifier = Modifier.padding(top = 6.dp))
                        Text("Relay keeps only a hash, so it won't show this PIN again.", style = T.small, color = C.Muted, modifier = Modifier.padding(top = 4.dp))
                        Spacer(Modifier.height(12.dp))
                        Btn("Make another", { saved = null; pin = ""; label = "" }, kind = BtnKind.Tonal, height = 40.dp)
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Field(pin, { v -> pin = v.filter { it.isDigit() }.take(8) }, Modifier.weight(1f), placeholder = "4–8 digits",
                                style = T.title.copy(letterSpacing = 3.sp), keyboard = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                            Spacer(Modifier.width(8.dp))
                            Btn("Pick for me", { pin = OneUse.generate() }, kind = BtnKind.Ghost, height = 44.dp)
                        }
                        Text(
                            when {
                                weak -> "Easy to guess. Pick another, or let Relay pick."
                                else -> "Locks with a fixed PIN length still take it: they show an Unlock button while a one-use PIN of another length is active."
                            }, style = T.small, color = if (weak) C.Warn else C.Muted, modifier = Modifier.padding(top = 8.dp))
                        Spacer(Modifier.height(12.dp))
                        Field(label, { label = it.take(40) }, Modifier.fillMaxWidth(), placeholder = "Name (optional), e.g. For Mom")
                        Text("Stops working after", style = T.small, color = C.Sub, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
                        ChoiceRow(OneUse.PHONE_EXPIRY.map { it.toString() to expiryLabel(it) }, ttl.toString(), { ttl = it.toLong() })
                        Spacer(Modifier.height(16.dp))
                        Btn("Save one-use PIN", {
                            onSave(pin, label, ttl); saved = pin
                        }, Modifier.fillMaxWidth(), enabled = pinOk && !weak && !full)
                        if (full) Text("You have ${OneUse.MAX_ACTIVE} active. Remove one first.", style = T.small, color = C.Warn, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            }
            item {
                Row(Modifier.padding(top = 18.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Raised).padding(12.dp)) {
                    Icon(Ico.get("lock"), null, tint = C.Sub, modifier = Modifier.size(16.dp).padding(top = 1.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("It opens the lock whatever its unlock method, including Watch and PIN. Wrong guesses count toward the lock's try limit. Each use is in Activity.",
                        style = T.small, color = C.Sub)
                }
            }
        }
    }
}
