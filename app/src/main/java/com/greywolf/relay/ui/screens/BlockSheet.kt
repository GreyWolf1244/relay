package com.greywolf.relay.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.greywolf.relay.core.*
import com.greywolf.relay.ui.components.*
import com.greywolf.relay.ui.theme.*

/** Lists the block editor can offer (read from the phone by the ViewModel). */
data class PickLists(
    val btDevices: List<Pair<String, String>> = emptyList(),
    val btAllowed: Boolean = true,
    val apps: List<Pair<String, String>> = emptyList(),
    val currentSsid: String? = null,
    val vars: List<String> = emptyList(),
    /** Rules a "Run rule" watch button can run: id to name. */
    val rules: List<Pair<String, String>> = emptyList(),
)

/** Settings for one block (bottom-sheet content). Changes are kept locally until Save. */
@Composable
fun BlockEditor(block: Block, lists: PickLists, onSave: (Block) -> Unit, onRemove: () -> Unit, onGrantBt: () -> Unit = {}) {
    val def = block.def ?: return
    if (def.type == "lock") { LockEditor(block, onSave, onRemove); return }
    var b by remember(block.uid) { mutableStateOf(block) }
    var pinA by remember(block.uid) { mutableStateOf("") }
    var pinB by remember(block.uid) { mutableStateOf("") }
    val pinParam = def.params.firstOrNull { it.kind == PKind.Pin }
    val pinError = pinParam != null && (pinA.isNotEmpty() || pinB.isNotEmpty()) && (!PinHash.validPin(pinA) || pinA != pinB)
    val pinMissing = pinParam != null && !PinHash.isSet(b.p(pinParam.key)) && pinA.isEmpty()

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(def.icon, size = 44.dp, tint = C.Accent, bg = C.AccentSoft)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(def.title, style = T.h1)
                Text(def.description, style = T.small, color = C.Muted, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (def.limitation != null) {
            Row(Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Raised).padding(12.dp)) {
                Icon(Ico.get("warn"), null, tint = C.Warn, modifier = Modifier.size(16.dp).padding(top = 1.dp))
                Spacer(Modifier.width(10.dp))
                Text(def.limitation, style = T.small, color = C.Sub)
            }
        }
        def.params.forEach { p ->
            Spacer(Modifier.height(20.dp))
            Text((p.label + if (p.optional) "  ·  optional" else "").uppercase(), style = T.label, color = C.Muted,
                modifier = Modifier.padding(bottom = 8.dp))
            ParamField(p, b, lists, { b = it }, onGrantBt, pinA, pinB, { pinA = it }, { pinB = it })
            if (p.hint.isNotBlank() && p.kind !is PKind.BtDevice && p.kind !is PKind.Ssid && p.kind !is PKind.App && p.kind !is PKind.RuleRef)
                Text(p.hint, style = T.small, color = C.Muted, modifier = Modifier.padding(top = 6.dp))
        }
        if (pinError) Text("PINs need 4–12 digits and must match.", style = T.small, color = C.Bad, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(26.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn("Remove", onRemove, kind = BtnKind.Danger, icon = "trash")
            Btn("Save", {
                var out = b
                if (pinParam != null && pinA.isNotEmpty() && !pinError) out = out.with(pinParam.key, PinHash.hash(pinA))
                onSave(out)
            }, Modifier.weight(1f), enabled = !pinError && !pinMissing)
        }
    }
}

@Composable
private fun ParamField(
    p: Param, b: Block, lists: PickLists, set: (Block) -> Unit, onGrantBt: () -> Unit,
    pinA: String, pinB: String, setA: (String) -> Unit, setB: (String) -> Unit,
) {
    val v = b.p(p.key)
    when (val k = p.kind) {
        PKind.Text -> Field(v, { set(b.with(p.key, it)) }, Modifier.fillMaxWidth(), placeholder = p.hint.ifBlank { p.label })
        PKind.LongText -> Field(v, { set(b.with(p.key, it)) }, Modifier.fillMaxWidth(), placeholder = p.hint.ifBlank { p.label }, singleLine = false)
        is PKind.Number -> Row(verticalAlignment = Alignment.CenterVertically) {
            Field(v, { s -> set(b.with(p.key, s.filter { it.isDigit() }.take(6))) }, Modifier.width(140.dp), placeholder = p.default,
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Number))
            Spacer(Modifier.width(10.dp)); Text(k.suffix, style = T.body, color = C.Sub)
        }
        is PKind.Slider -> {
            val cur = (v.toIntOrNull() ?: p.default.toIntOrNull() ?: k.min).coerceIn(k.min, k.max)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Slider(cur.toFloat(), { set(b.with(p.key, (Math.round(it / k.step) * k.step).toString())) }, Modifier.weight(1f),
                    valueRange = k.min.toFloat()..k.max.toFloat(),
                    colors = SliderDefaults.colors(thumbColor = C.Accent, activeTrackColor = C.Accent, inactiveTrackColor = C.Raised,
                        activeTickColor = C.Accent, inactiveTickColor = C.Raised))
                Spacer(Modifier.width(12.dp))
                Text("$cur${k.suffix}", style = T.title, modifier = Modifier.width(56.dp), textAlign = TextAlign.End)
            }
        }
        is PKind.Choice -> ChoiceRow(k.options, v.ifBlank { p.default }, { set(b.with(p.key, it)) })
        PKind.Time -> TimeField(Clock.parse(v.ifBlank { p.default }, 1350)) { set(b.with(p.key, Clock.fmt(it))) }
        PKind.Days -> DaysField(v.toIntOrNull() ?: Days.ALL) { set(b.with(p.key, it.toString())) }
        PKind.BtDevice -> OptionList(
            listOf("" to (p.hint.ifBlank { "Any device" })) + lists.btDevices, v, { addr, name -> set(b.with(p.key to addr, "${p.key}Name" to if (addr.isBlank()) "" else name)) },
            empty = if (!lists.btAllowed) "Allow “Nearby devices” to pick from your paired devices." else "No paired devices found.",
            emptyAction = if (!lists.btAllowed) ("Allow" to onGrantBt) else null,
            selectedFallback = b.p("${p.key}Name"),
        )
        PKind.App -> AppList(lists.apps, v, b.p("${p.key}Name"), p.optional, p.hint) { pkg, name -> set(b.with(p.key to pkg, "${p.key}Name" to name)) }
        PKind.Ssid -> Column {
            Field(v, { set(b.with(p.key, it)) }, Modifier.fillMaxWidth(), placeholder = p.hint.ifBlank { "Network name" }, leading = "wifi")
            lists.currentSsid?.let { s -> if (s != v) Chip("Use current: $s", Tone.Accent, Modifier.padding(top = 8.dp), onClick = { set(b.with(p.key, s)) }) }
        }
        PKind.Variable -> Column {
            Field(v, { s -> set(b.with(p.key, s.filter { it.isLetterOrDigit() || it == '_' }.take(32))) }, Modifier.fillMaxWidth(), placeholder = "name", leading = "variable")
            if (lists.vars.isNotEmpty()) FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                lists.vars.filter { it != v }.take(8).forEach { n -> Chip(n, Tone.Neutral, onClick = { set(b.with(p.key, n)) }) }
            }
        }
        PKind.RuleRef -> OptionList(
            listOf("" to p.hint.ifBlank { "None" }) + lists.rules, v, { id, name -> set(b.with(p.key to id, "${p.key}Name" to if (id.isBlank()) "" else name)) },
            empty = "No other rules yet.", emptyAction = null, selectedFallback = b.p("${p.key}Name"),
        )
        PKind.IconPick -> FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val cur = v.ifBlank { p.default }
            com.greywolf.relay.link.NoteIcons.all.forEach { name ->
                val on = name == cur
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(if (on) C.AccentSoft else C.Raised)
                        .border(1.dp, if (on) C.Accent.copy(alpha = 0.7f) else C.Line, RoundedCornerShape(14.dp))
                        .clickable { set(b.with(p.key, name)) },
                    contentAlignment = Alignment.Center,
                ) { Icon(Ico.get(name), name, tint = if (on) C.Accent else C.Sub, modifier = Modifier.size(20.dp)) }
            }
        }
        PKind.ColorPick -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val cur = v.ifBlank { p.default }
            com.greywolf.relay.link.NoteColors.all.forEach { (name, argb) ->
                val on = name == cur
                Box(
                    Modifier.size(36.dp).clip(CircleShape).border(2.dp, if (on) C.Text else androidx.compose.ui.graphics.Color.Transparent, CircleShape)
                        .padding(4.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(argb)).clickable { set(b.with(p.key, name)) },
                    contentAlignment = Alignment.Center,
                ) { if (on) Icon(Ico.get("check"), name, tint = C.AccentInk, modifier = Modifier.size(16.dp)) }
            }
        }
        PKind.Pin -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val set0 = PinHash.isSet(v)
            Field(pinA, { s -> setA(s.filter { it.isDigit() }.take(12)) }, Modifier.fillMaxWidth(), placeholder = if (set0) "New PIN (leave empty to keep)" else "PIN (4–12 digits)",
                keyboard = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), style = T.body)
            Field(pinB, { s -> setB(s.filter { it.isDigit() }.take(12)) }, Modifier.fillMaxWidth(), placeholder = "Type it again",
                keyboard = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
            Text(if (set0) "A PIN is set. Only a scrambled (hashed) copy is stored." else "Only a scrambled (hashed) copy is stored, never the PIN itself.",
                style = T.small, color = C.Muted)
        }
    }
}

@Composable
private fun OptionList(
    options: List<Pair<String, String>>, selected: String, onSelect: (String, String) -> Unit,
    empty: String, emptyAction: Pair<String, () -> Unit>?, selectedFallback: String,
) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Raised)) {
        val shown = if (selected.isNotBlank() && options.none { it.first == selected }) options + (selected to selectedFallback.ifBlank { selected }) else options
        shown.forEachIndexed { i, (k, label) ->
            if (i > 0) Divider()
            Row(Modifier.fillMaxWidth().clickable { onSelect(k, label) }.padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = T.body, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (k == selected) Icon(Ico.get("check"), null, tint = C.Accent, modifier = Modifier.size(18.dp))
            }
        }
        if (options.size <= 1) {
            Divider()
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(empty, style = T.small, color = C.Muted, modifier = Modifier.weight(1f))
                emptyAction?.let { (t, f) -> Btn(t, f, kind = BtnKind.Ghost, height = 34.dp) }
            }
        }
    }
}

@Composable
private fun AppList(apps: List<Pair<String, String>>, selected: String, selectedName: String, optional: Boolean, hint: String, onSelect: (String, String) -> Unit) {
    var q by remember { mutableStateOf("") }
    Column {
        if (selected.isNotBlank()) Chip(selectedName.ifBlank { selected }, Tone.Accent, Modifier.padding(bottom = 8.dp), icon = "check")
        Field(q, { q = it }, Modifier.fillMaxWidth(), placeholder = "Search apps", leading = "search")
        val shown = apps.filter { q.isBlank() || it.second.contains(q, true) || it.first.contains(q, true) }.take(40)
        Column(Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Raised)) {
            if (optional) {
                AppRow(hint.ifBlank { "Any app" }, selected.isBlank()) { onSelect("", "") }
            }
            shown.forEachIndexed { i, (pkg, name) ->
                if (i > 0 || optional) Divider()
                AppRow(name, pkg == selected) { onSelect(pkg, name) }
            }
            if (shown.isEmpty()) Text("No apps match.", style = T.small, color = C.Muted, modifier = Modifier.padding(14.dp))
        }
    }
}

@Composable
private fun AppRow(name: String, on: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = T.body, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (on) Icon(Ico.get("check"), null, tint = C.Accent, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun TimeField(minute: Int, onChange: (Int) -> Unit) {
    val h = minute / 60; val m = minute % 60
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Raised).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Stepper({ onChange(((h + 23) % 24) * 60 + m) }, { onChange(((h + 1) % 24) * 60 + m) })
        Text(Clock.label(minute), style = T.h1, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
        Stepper({ onChange(h * 60 + ((m + 55) % 60)) }, { onChange(h * 60 + ((m + 5) % 60)) })
    }
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Text("hour", style = T.small, color = C.Muted, modifier = Modifier.width(88.dp), textAlign = TextAlign.Center)
        Spacer(Modifier.weight(1f))
        Text("minute", style = T.small, color = C.Muted, modifier = Modifier.width(88.dp), textAlign = TextAlign.Center)
    }
}

@Composable
private fun Stepper(onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(Modifier.clip(CircleShape).background(C.Surface)) {
        IconBtn("down", onMinus, size = 44.dp, tint = C.Text, desc = "Less")
        IconBtn("up", onPlus, size = 44.dp, tint = C.Text, desc = "More")
    }
}

@Composable
fun DaysField(mask: Int, onChange: (Int) -> Unit) {
    val m = if (mask == 0) Days.ALL else mask
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            (0..6).forEach { i ->
                val on = (m shr i) and 1 == 1
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(if (on) C.Accent else C.Raised)
                        .border(1.dp, if (on) C.Accent else C.Line, CircleShape)
                        .clickable { val n = m xor (1 shl i); onChange(if (n == 0) m else n) },
                    contentAlignment = Alignment.Center,
                ) { Text(Days.SHORT[i], style = T.bodyStrong, color = if (on) C.AccentInk else C.Sub) }
            }
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Every day", if (m == Days.ALL) Tone.Accent else Tone.Neutral, onClick = { onChange(Days.ALL) })
            Chip("Weekdays", if (m == Days.WEEKDAYS) Tone.Accent else Tone.Neutral, onClick = { onChange(Days.WEEKDAYS) })
            Chip("Weekends", if (m == Days.WEEKENDS) Tone.Accent else Tone.Neutral, onClick = { onChange(Days.WEEKENDS) })
        }
    }
}
