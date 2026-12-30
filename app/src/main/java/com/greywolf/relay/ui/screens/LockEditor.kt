package com.greywolf.relay.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.greywolf.relay.core.*
import com.greywolf.relay.lock.LockPhoto
import com.greywolf.relay.ui.components.*
import com.greywolf.relay.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime

private enum class LockTab(val label: String) { LOOK("Look"), TEXT("Text"), KEYPAD("Keypad"), BEHAVIOR("Behavior"), UNLOCK("Unlock") }

/**
 * The "Lock screen with PIN" settings: a live preview on top, then five clear sections (Look, Text, Keypad, Behavior,
 * Unlock) so the many options never sit on one long page. Changes stay local until Save; only a PIN hash is stored.
 * [previewPhoto] and [startTab] are for screenshots.
 */
@Composable
fun LockEditor(
    block: Block,
    onSave: (Block) -> Unit,
    onRemove: () -> Unit,
    startTab: Int = 0,
    previewPhoto: ImageBitmap? = null,
    previewWatch: Boolean = false,
) {
    val def = block.def ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var b by remember(block.uid) { mutableStateOf(block) }
    var tab by remember(block.uid) { mutableStateOf(LockTab.entries[startTab.coerceIn(0, 4)]) }
    var pinA by remember(block.uid) { mutableStateOf("") }
    var pinB by remember(block.uid) { mutableStateOf("") }
    var showWatchInPreview by remember(block.uid) { mutableStateOf(previewWatch) }
    val style = LockStyle.from(b.params)
    val savedLen = LockStyle.from(block.params).pinLen
    val hasPin = PinHash.isSet(b.p("pin"))
    val lenChanged = hasPin && style.pinLen != savedLen
    val pinOkShape = pinA.isEmpty() || (if (style.pinLen > 0) pinA.length == style.pinLen else PinHash.validPin(pinA))
    val pinError = (pinA.isNotEmpty() || pinB.isNotEmpty()) && (!pinOkShape || pinA != pinB)
    val pinMissing = (!hasPin || lenChanged) && pinA.isEmpty()

    var photo by remember(block.uid) { mutableStateOf(previewPhoto) }
    LaunchedEffect(style.bgPhoto, style.blur, style.bg) {
        if (previewPhoto == null && style.bg == "photo" && style.bgPhoto.isNotBlank())
            photo = withContext(Dispatchers.IO) { LockPhoto.load(ctx, style.bgPhoto, style.blur) }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val name = withContext(Dispatchers.IO) { LockPhoto.import(ctx, uri) }
            if (name != null) b = b.with("bg" to "photo", "bgPhoto" to name)
        }
    }
    fun set(k: String, v: String) { b = b.with(k, v) }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(def.icon, size = 44.dp, tint = C.Accent, bg = C.AccentSoft)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Lock screen", style = T.h1)
                Text("Your own lock: how it looks, the keypad, and how it opens.", style = T.small, color = C.Muted, modifier = Modifier.padding(top = 2.dp))
            }
        }

        // ---------- live preview ----------
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(C.Raised).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            LockPreview(style.copy(method = if (showWatchInPreview) style.method else if (style.method == UnlockMethod.WATCH) UnlockMethod.PIN else style.method),
                photo, if (showWatchInPreview && style.method.usesWatch) WatchAsk.Waiting(Long.MAX_VALUE) else WatchAsk.Off)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("PREVIEW", style = T.label, color = C.Muted)
                Text(summary(style), style = T.small, color = C.Sub, modifier = Modifier.padding(top = 6.dp))
                if (style.method.usesWatch) {
                    Spacer(Modifier.height(12.dp))
                    MiniSwitch(listOf("Keypad", "Watch"), if (showWatchInPreview) 1 else 0) { showWatchInPreview = it == 1 }
                }
            }
        }

        // ---------- sections ----------
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth().clip(CircleShape).background(C.Raised).padding(4.dp)) {
            LockTab.entries.forEach { t ->
                val on = t == tab
                Box(Modifier.weight(1f).clip(CircleShape).background(if (on) C.Accent else Color.Transparent).clickable(role = Role.Tab) { tab = t }
                    .padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                    Text(t.label, style = T.small.copy(fontWeight = androidx.compose.ui.text.font.FontWeight(650)), color = if (on) C.AccentInk else C.Sub, maxLines = 1,
                        softWrap = false)
                }
            }
        }
        Spacer(Modifier.height(6.dp))

        when (tab) {
            LockTab.LOOK -> {
                Label("Background")
                ChoiceRow(listOf("solid" to "Color", "gradient" to "Gradient", "photo" to "Photo"), style.bg, { set("bg", it) })
                Spacer(Modifier.height(12.dp))
                when (style.bg) {
                    "gradient" -> FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LockPalette.gradients.forEach { (k, cols) ->
                            Swatch(k == style.bgGradient, LockPalette.gradientNames[k] ?: k, Brush.verticalGradient(cols.map { Color(it) })) { set("bgGradient", k) }
                        }
                    }
                    "photo" -> Column {
                        Btn(if (style.bgPhoto.isBlank()) "Choose a photo" else "Change photo", { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            kind = BtnKind.Tonal, icon = "plus", height = 42.dp)
                        if (style.bgPhoto.isBlank() && photo == null) Text("Until you pick one, the lock uses the color below.", style = T.small, color = C.Muted, modifier = Modifier.padding(top = 6.dp))
                        SliderRow("Blur", style.blur) { set("bgBlur", it.toString()) }
                        SliderRow("Dim", style.dim) { set("bgDim", it.toString()) }
                    }
                    else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        LockPalette.solids.forEach { (k, c) ->
                            Swatch(k == style.bgColor, LockPalette.solidNames[k] ?: k, Brush.verticalGradient(listOf(Color(c), Color(c)))) { set("bgColor", k) }
                        }
                    }
                }
                Label("Accent")
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LockPalette.accents.forEach { (k, c) ->
                        val on = k == style.accent
                        Box(Modifier.size(36.dp).clip(CircleShape).border(2.dp, if (on) C.Text else Color.Transparent, CircleShape).padding(4.dp)
                            .clip(CircleShape).background(Color(c)).clickable(role = Role.RadioButton) { set("accent", k) }, contentAlignment = Alignment.Center) {
                            if (on) Icon(Ico.get("check"), k, tint = C.AccentInk, modifier = Modifier.size(16.dp))
                        }
                    }
                }
                Label("Clock")
                ChoiceRow(listOf("large" to "Large", "minimal" to "Minimal", "off" to "Hidden"), style.clock, { set("clock", it) })
                Spacer(Modifier.height(8.dp))
                SwitchRow("Show the date", null, style.showDate) { set("date", if (it) "yes" else "no") }
            }
            LockTab.TEXT -> {
                Label("Title  ·  optional")
                Field(b.p("title"), { set("title", it.take(60)) }, Modifier.fillMaxWidth(), placeholder = "Bedtime")
                Label("Message")
                Field(b.p("message"), { set("message", it.take(160)) }, Modifier.fillMaxWidth(), placeholder = "Phone's resting.", singleLine = false)
                Label("Owner line  ·  optional")
                Field(b.p("owner"), { set("owner", it.take(80)) }, Modifier.fillMaxWidth(), placeholder = "Daniel's phone · if found, call 218-…")
                Text("{battery}, {time}, {ssid} and your {variables} are filled in when the lock shows.", style = T.small, color = C.Muted, modifier = Modifier.padding(top = 10.dp))
            }
            LockTab.KEYPAD -> {
                Label("PIN length")
                val lens = (if (savedLen == 0) listOf("0" to "Any") else emptyList()) + (4..8).map { it.toString() to "$it digits" }
                ChoiceRow(lens, style.pinLen.toString(), { set("pinLen", it); pinA = ""; pinB = "" })
                if (style.pinLen > 0) Text("Unlocks as soon as the last digit is typed.", style = T.small, color = C.Muted, modifier = Modifier.padding(top = 6.dp))
                Label(if (hasPin && !lenChanged) "Change PIN  ·  optional" else "PIN")
                val max = if (style.pinLen > 0) style.pinLen else 12
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(pinA, { s -> pinA = s.filter { it.isDigit() }.take(max) }, Modifier.fillMaxWidth(),
                        placeholder = when { hasPin && !lenChanged -> "New PIN (leave empty to keep)"; style.pinLen > 0 -> "${style.pinLen}-digit PIN"; else -> "PIN (4–12 digits)" },
                        keyboard = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                    Field(pinB, { s -> pinB = s.filter { it.isDigit() }.take(max) }, Modifier.fillMaxWidth(), placeholder = "Type it again",
                        keyboard = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                    Text(when {
                        pinError -> if (style.pinLen > 0) "The PIN needs exactly ${style.pinLen} digits, typed the same twice." else "PINs need 4–12 digits and must match."
                        lenChanged -> "New length: type a new ${style.pinLen}-digit PIN."
                        hasPin -> "A PIN is set. Only a scrambled (hashed) copy is stored."
                        else -> "Only a scrambled (hashed) copy is stored, never the PIN itself."
                    }, style = T.small, color = if (pinError || lenChanged) C.Warn else C.Muted)
                }
                Label("Keys")
                ChoiceRow(listOf("round" to "Round", "minimal" to "Minimal"), style.keys, { set("keys", it) })
                Spacer(Modifier.height(8.dp))
                SwitchRow("Shuffle the keys", "A new order every time, so smudges and onlookers learn nothing.", style.shuffle) { set("shuffle", if (it) "yes" else "no") }
                SwitchRow("Vibrate on key press", null, style.haptics) { set("haptics", if (it) "yes" else "no") }
                SwitchRow("Hide digits while typing", "Off shows the numbers you type.", style.hideDigits) { set("hide", if (it) "yes" else "no") }
            }
            LockTab.BEHAVIOR -> {
                Label("Unlock by itself after")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Field(b.p("auto"), { s -> set("auto", s.filter { it.isDigit() }.take(3)) }, Modifier.width(120.dp), placeholder = "0",
                        keyboard = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Spacer(Modifier.width(10.dp)); Text("min  ·  0 = never", style = T.body, color = C.Sub)
                }
                Label("Wrong PIN limit")
                ChoiceRow(LockStyle.TRY_CHOICES.map { it.toString() to "$it tries" }, style.tries.toString(), { set("tries", it) })
                Label("Then wait")
                ChoiceRow(LockStyle.WAIT_CHOICES.map { it.toString() to Fmt.duration(it) }, style.waitSec.toString(), { set("wait", it) })
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Raised).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ico.get("phone"), null, tint = C.Bad, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Emergency call", style = T.bodyStrong)
                        Text("Always on the lock screen. It can't be turned off.", style = T.small, color = C.Muted)
                    }
                    Chip("Always on", Tone.Good)
                }
                def.limitation?.let {
                    Row(Modifier.padding(top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(C.Raised).padding(12.dp)) {
                        Icon(Ico.get("warn"), null, tint = C.Warn, modifier = Modifier.size(16.dp).padding(top = 1.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(it, style = T.small, color = C.Sub)
                    }
                }
            }
            LockTab.UNLOCK -> {
                Label("Unlock with")
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Raised)) {
                    MethodRow(UnlockMethod.PIN, "Type your PIN.", style.method) { set("unlock", it.key) }
                    Divider()
                    MethodRow(UnlockMethod.WATCH, "Your watch asks “Unlock phone?”. “Use PIN instead” appears after the wait below. If no watch is connected at all, the PIN pad shows right away.",
                        style.method) { set("unlock", it.key) }
                    Divider()
                    MethodRow(UnlockMethod.BOTH, "Both are needed. If the watch can't be reached at all, the PIN alone opens it, and the lock screen says so.",
                        style.method) { set("unlock", it.key) }
                }
                if (style.method == UnlockMethod.WATCH) {
                    Label("Offer “Use PIN instead” after")
                    ChoiceRow(LockStyle.PIN_AFTER_CHOICES.filter { it <= style.watchTtlSec }.map { it.toString() to if (it == 0) "Right away" else "$it s" },
                        style.pinAfterSec.toString(), { set("pinAfter", it) })
                }
                if (style.method.usesWatch) {
                    Label("The watch's request lasts")
                    ChoiceRow(LockStyle.TTL_CHOICES.map { it.toString() to "$it s" }, style.watchTtlSec.toString(), { set("watchTtl", it) })
                    Text("Needs Relay on your watch, linked in Settings › Watch (Bluetooth, or the PIN-paired Wi-Fi link).",
                        style = T.small, color = C.Muted, modifier = Modifier.padding(top = 10.dp))
                }
                Text("One-use PINs (Settings › One-use PINs, or made on your watch) open this lock once, whichever method you pick.",
                    style = T.small, color = C.Muted, modifier = Modifier.padding(top = 10.dp))
            }
        }

        if (pinMissing && tab != LockTab.KEYPAD)
            Text(if (lenChanged) "Set a new ${style.pinLen}-digit PIN in Keypad to save." else "Set a PIN in Keypad to save.", style = T.small, color = C.Warn,
                modifier = Modifier.padding(top = 16.dp).clickable { tab = LockTab.KEYPAD })
        Spacer(Modifier.height(22.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn("Remove", onRemove, kind = BtnKind.Danger, icon = "trash")
            Btn("Save", {
                var out = b
                if (pinA.isNotEmpty() && !pinError) out = out.with("pin", PinHash.hash(pinA))
                onSave(out)
            }, Modifier.weight(1f), enabled = !pinError && !pinMissing)
        }
    }
}

private fun summary(s: LockStyle): String = buildList {
    add(when (s.bg) { "photo" -> "Photo"; "gradient" -> LockPalette.gradientNames[s.bgGradient] ?: "Gradient"; else -> LockPalette.solidNames[s.bgColor] ?: "Color" } + " background")
    add(if (s.pinLen > 0) "${s.pinLen}-digit PIN" else "PIN")
    if (s.shuffle) add("shuffled keys")
    add(when (s.method) { UnlockMethod.PIN -> "PIN unlock"; UnlockMethod.WATCH -> "approve on watch"; UnlockMethod.BOTH -> "watch + PIN" })
}.joinToString(" · ")

/** The real lock screen, laid out at phone size and scaled down. Not touchable. */
@Composable
private fun LockPreview(style: LockStyle, photo: ImageBitmap?, watch: WatchAsk) {
    val scale = 0.34f
    val w = 392.dp; val h = 820.dp
    Box(Modifier.size(w * scale, h * scale).clip(RoundedCornerShape(16.dp)).border(1.dp, C.Line, RoundedCornerShape(16.dp))
        .pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent().changes.forEach { it.consume() } } } },
        contentAlignment = Alignment.Center) {
        Box(Modifier.requiredSize(w, h).graphicsLayerScale(scale)) {
            LockScreen(style, 0, { PinResult.Unlocked }, {}, watch = watch, photo = photo, clock = { LocalDateTime.of(2026, 12, 29, 22, 31) },
                initialDigits = if (style.pinLen in 1..2) "1" else "12", live = false, keySeed = 7)
        }
    }
}

private fun Modifier.graphicsLayerScale(s: Float) = this.graphicsLayer(scaleX = s, scaleY = s)

@Composable
private fun Label(t: String) {
    Text(t.uppercase(), style = T.label, color = C.Muted, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
}

@Composable
private fun Swatch(on: Boolean, name: String, brush: Brush, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(54.dp, 40.dp).clip(RoundedCornerShape(12.dp)).background(brush)
            .border(if (on) 2.dp else 1.dp, if (on) C.Accent else C.Line, RoundedCornerShape(12.dp)).clickable(role = Role.RadioButton, onClick = onClick),
            contentAlignment = Alignment.Center) {
            if (on) Icon(Ico.get("check"), name, tint = C.Text, modifier = Modifier.size(16.dp))
        }
        Text(name, style = T.small, color = if (on) C.Text else C.Muted, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun SliderRow(label: String, value: Int, onChange: (Int) -> Unit) {
    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = T.bodyStrong, modifier = Modifier.width(48.dp))
        Slider(value.toFloat(), { onChange(Math.round(it / 5f) * 5) }, Modifier.weight(1f), valueRange = 0f..100f,
            colors = SliderDefaults.colors(thumbColor = C.Accent, activeTrackColor = C.Accent, inactiveTrackColor = C.Line))
        Text("$value%", style = T.small, color = C.Sub, modifier = Modifier.width(44.dp), textAlign = TextAlign.End)
    }
}

@Composable
private fun SwitchRow(title: String, sub: String?, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onChange(!on) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = T.bodyStrong)
            if (sub != null) Text(sub, style = T.small, color = C.Muted, modifier = Modifier.padding(top = 2.dp))
        }
        Spacer(Modifier.width(12.dp))
        Toggle(on, onChange)
    }
}

@Composable
private fun MethodRow(m: UnlockMethod, sub: String, selected: UnlockMethod, onPick: (UnlockMethod) -> Unit) {
    val on = m == selected
    Row(Modifier.fillMaxWidth().clickable(role = Role.RadioButton) { onPick(m) }.padding(14.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 2.dp).size(20.dp).clip(CircleShape).border(2.dp, if (on) C.Accent else C.Faint, CircleShape), contentAlignment = Alignment.Center) {
            if (on) Box(Modifier.size(10.dp).clip(CircleShape).background(C.Accent))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(m.label, style = T.bodyStrong, color = if (on) C.Text else C.Sub)
                if (m.usesWatch) { Spacer(Modifier.width(6.dp)); Icon(Ico.get("watch"), null, tint = if (on) C.Accent else C.Muted, modifier = Modifier.size(14.dp)) }
            }
            Text(sub, style = T.small, color = C.Muted, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun MiniSwitch(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.clip(CircleShape).background(C.Surface).padding(3.dp)) {
        options.forEachIndexed { i, o ->
            val on = i == selected
            Text(o, style = T.small, color = if (on) C.Text else C.Muted,
                modifier = Modifier.clip(CircleShape).background(if (on) C.Line else Color.Transparent).clickable { onSelect(i) }.padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
}
