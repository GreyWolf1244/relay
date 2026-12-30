package com.greywolf.relay.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.greywolf.relay.core.*
import com.greywolf.relay.ui.components.Ico
import com.greywolf.relay.ui.theme.*
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** What the lock overlay says about a typed PIN. */
sealed interface PinResult {
    data object Unlocked : PinResult
    /** Wrong PIN or a lockout: shake, clear, show [msg]. */
    data class Wrong(val msg: String) : PinResult
    /** Right PIN, but the other half ("Watch and PIN") isn't there yet. */
    data class Waiting(val msg: String) : PinResult
}

fun lockAccent(s: LockStyle) = Color(LockPalette.accents[s.accent] ?: LockPalette.accents.getValue("blue"))

/** The lock's background: a solid colour, a gradient, or the picked photo (pre-blurred) with a dim layer. */
@Composable
fun LockBackground(style: LockStyle, photo: ImageBitmap?, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize()) {
        when {
            style.bg == "photo" && photo != null -> {
                Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.High)
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.15f + 0.75f * style.dim / 100f)))
            }
            style.bg == "gradient" -> {
                val cols = (LockPalette.gradients[style.bgGradient] ?: LockPalette.gradients.getValue("aurora")).map { Color(it) }
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(cols)))
            }
            else -> Box(Modifier.fillMaxSize().background(Color(LockPalette.solids[style.bgColor] ?: LockPalette.solids.getValue("night"))))
        }
    }
}

/**
 * Relay's lock screen. [onSubmit] answers a typed PIN. Emergency call is always on screen. With a watch unlock method,
 * [watch] drives the "Check your watch" state and the fallback line. [clock], [initialDigits], [live] and [keySeed]
 * are for screenshots and the editor's preview.
 */
@Composable
fun LockScreen(
    style: LockStyle,
    unlocksAt: Long,
    onSubmit: (String) -> PinResult,
    onEmergency: () -> Unit,
    watch: WatchAsk = WatchAsk.Off,
    onUsePin: () -> Unit = {},
    onAskAgain: () -> Unit = {},
    photo: ImageBitmap? = null,
    clock: () -> LocalDateTime = { LocalDateTime.now() },
    initialDigits: String = "",
    live: Boolean = true,
    keySeed: Long = remember { System.nanoTime() },
    /** Lengths of live one-use PINs, so the keypad lets them be typed. */
    oneUseLens: Set<Int> = emptySet(),
    modifier: Modifier = Modifier,
) {
    val entry = KeyEntry(style, oneUseLens)
    var digits by remember { mutableStateOf(initialDigits) }
    var error by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableStateOf(clock()) }
    val shake = remember { Animatable(0f) }
    val haptic = LocalHapticFeedback.current
    val accent = lockAccent(style)
    val keys = remember(style.shuffle, keySeed) { Keypad.order(style.shuffle, keySeed) }
    if (live) LaunchedEffect(Unit) { while (true) { delay(15_000); now = clock() } }
    LaunchedEffect(error) {
        if (error != null) {
            shake.snapTo(0f)
            for (x in listOf(18f, -14f, 10f, -6f, 0f)) shake.animateTo(x, spring(dampingRatio = 0.4f, stiffness = 2200f))
        }
    }
    fun buzz(t: HapticFeedbackType) { if (style.haptics) haptic.performHapticFeedback(t) }
    fun submit() {
        when (val r = onSubmit(digits)) {
            PinResult.Unlocked -> { note = null; error = null }
            is PinResult.Wrong -> { error = r.msg; note = null; digits = ""; buzz(HapticFeedbackType.LongPress) }
            is PinResult.Waiting -> { note = r.msg; error = null; digits = "" }
        }
    }

    val keypad = WatchFlow.keypadVisible(style.method, watch)
    val statusLine = if (style.method.usesWatch) WatchFlow.line(style.method, watch) else null

    Box(modifier.fillMaxSize()) {
        LockBackground(style, photo)
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(if (keypad) 0.5f else 0.8f))
            // ---- clock / date / text ----
            if (style.clock == "off") {
                Box(Modifier.size(52.dp).clip(CircleShape).background(accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                    Icon(Ico.get("lock"), null, tint = accent, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.height(14.dp))
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Ico.get("lock"), null, tint = accent, modifier = Modifier.size(15.dp))
                    if (style.showDate) {
                        Spacer(Modifier.width(7.dp))
                        Text(now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), style = T.bodyStrong, color = C.Text.copy(alpha = 0.85f))
                    }
                }
                val big = style.clock == "large"
                Text(now.format(DateTimeFormatter.ofPattern("h:mm")),
                    style = T.display.copy(fontSize = if (big) 76.sp else 44.sp, fontWeight = FontWeight(if (big) 650 else 300),
                        letterSpacing = (if (big) -3 else -1).sp, lineHeight = if (big) 84.sp else 50.sp),
                    modifier = Modifier.padding(top = 2.dp))
            }
            if (style.clock == "off" && style.showDate)
                Text(now.format(DateTimeFormatter.ofPattern("EEEE, MMMM d")), style = T.bodyStrong, color = C.Sub, modifier = Modifier.padding(bottom = 4.dp))
            if (style.title.isNotBlank())
                Text(style.title, style = T.title.copy(fontSize = 18.sp), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp))
            if (style.message.isNotBlank())
                Text(style.message, style = T.body, color = C.Text.copy(alpha = 0.72f), textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp))
            if (style.owner.isNotBlank())
                Text(style.owner, style = T.small, color = C.Text.copy(alpha = 0.55f), textAlign = TextAlign.Center, maxLines = 2,
                    modifier = Modifier.padding(top = 8.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.06f)).padding(horizontal = 12.dp, vertical = 5.dp))
            if (unlocksAt > 0) {
                val t = java.time.Instant.ofEpochMilli(unlocksAt).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
                Text("Unlocks by itself at ${t.format(DateTimeFormatter.ofPattern("h:mm a"))}", style = T.small, color = C.Text.copy(alpha = 0.5f), modifier = Modifier.padding(top = 4.dp))
            }

            if (!keypad) {
                // ---- "Check your watch" ----
                Spacer(Modifier.weight(0.5f))
                WatchWaiting(accent, live)
                Spacer(Modifier.height(22.dp))
                Text(statusLine ?: "Check your watch", style = T.title, textAlign = TextAlign.Center)
                Text("Swipe Approve on your watch to unlock.", style = T.small, color = C.Text.copy(alpha = 0.6f), textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(22.dp))
                // "Use PIN instead" only appears after the lock's wait (default 20 s); the space is kept so nothing jumps
                Box(Modifier.height(44.dp), contentAlignment = Alignment.Center) {
                    androidx.compose.animation.AnimatedVisibility(WatchFlow.pinOffered(watch), enter = androidx.compose.animation.fadeIn(tween(400)),
                        exit = androidx.compose.animation.fadeOut(tween(150))) {
                        Text("Use PIN instead", style = T.bodyStrong, color = accent,
                            modifier = Modifier.clip(CircleShape).border(1.dp, accent.copy(alpha = 0.45f), CircleShape).clickable(role = Role.Button, onClick = onUsePin)
                                .padding(horizontal = 18.dp, vertical = 11.dp))
                    }
                }
                Spacer(Modifier.weight(1f))
            } else {
                // ---- PIN ----
                Spacer(Modifier.height(if (statusLine != null) 18.dp else 26.dp))
                if (statusLine != null) StatusPill(statusLine, watch, accent)
                Spacer(Modifier.height(16.dp))
                Row(Modifier.height(22.dp).graphicsLayer { translationX = shake.value }, horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    repeat(entry.dots(digits.length)) { i ->
                        val filled = i < digits.length
                        if (!style.hideDigits && filled) Text(digits[i].toString(), style = T.title.copy(fontSize = 19.sp), color = accent, modifier = Modifier.width(13.dp),
                            textAlign = TextAlign.Center)
                        else Box(Modifier.size(13.dp).clip(CircleShape).background(if (filled) accent else Color.Transparent)
                            .border(1.5.dp, if (filled) accent else C.Text.copy(alpha = 0.3f), CircleShape))
                    }
                }
                Text(error ?: note ?: " ", style = T.small, color = if (error != null) C.Bad else C.Good, textAlign = TextAlign.Center,
                    maxLines = 2, modifier = Modifier.padding(top = 10.dp))
                Spacer(Modifier.weight(0.4f))
                val minimal = style.keys == "minimal"
                Column(verticalArrangement = Arrangement.spacedBy(if (minimal) 6.dp else 14.dp)) {
                    keys.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                            row.forEach { k ->
                                val digit = k.isNotEmpty() && k != "⌫"
                                Box(
                                    Modifier.size(72.dp).clip(CircleShape)
                                        .background(if (digit && !minimal) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                                        .then(if (digit && !minimal) Modifier.border(1.dp, Color.White.copy(alpha = 0.05f), CircleShape) else Modifier)
                                        .then(if (k.isEmpty()) Modifier else Modifier.clickable(role = Role.Button) {
                                            buzz(HapticFeedbackType.TextHandleMove)
                                            error = null
                                            if (k == "⌫") digits = digits.dropLast(1)
                                            else if (digits.length < entry.maxDigits) {
                                                digits += k
                                                if (entry.autoSubmit && digits.length == style.pinLen) submit()
                                            }
                                        }),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (k == "⌫") Icon(Ico.get("back"), "Delete", tint = C.Text.copy(alpha = 0.7f), modifier = Modifier.size(22.dp))
                                    else Text(k, style = T.display.copy(fontSize = if (minimal) 30.sp else 28.sp, fontWeight = FontWeight(if (minimal) 400 else 600), letterSpacing = 0.sp))
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            // ---- bottom row: Emergency call is always here ----
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Emergency call", style = T.bodyStrong, color = C.Bad, maxLines = 1,
                    modifier = Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onEmergency).padding(horizontal = 12.dp, vertical = 12.dp))
                Spacer(Modifier.weight(1f))
                val canAsk = keypad && canAskAgain(style, watch)
                if (keypad && !entry.autoSubmit) {
                    Text("Unlock", style = T.bodyStrong, color = if (digits.length >= 4) accent else C.Text.copy(alpha = 0.25f),
                        modifier = Modifier.clip(CircleShape).clickable(enabled = digits.length >= 4, role = Role.Button) { submit() }
                            .padding(horizontal = 14.dp, vertical = 12.dp))
                } else if (canAsk) {
                    Text("Ask watch again", style = T.bodyStrong, color = accent, maxLines = 1,
                        modifier = Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onAskAgain).padding(horizontal = 12.dp, vertical = 12.dp))
                }
            }
            if (keypad && !entry.autoSubmit && canAskAgain(style, watch)) {
                Text("Ask watch again", style = T.small, color = accent,
                    modifier = Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onAskAgain).padding(horizontal = 12.dp, vertical = 6.dp))
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

private fun canAskAgain(style: LockStyle, w: WatchAsk) = style.method.usesWatch && w is WatchAsk.Fallback && w.why != WatchAsk.Why.NO_WATCH

@Composable
private fun StatusPill(text: String, w: WatchAsk, accent: Color) {
    val (dot, fg) = when {
        w == WatchAsk.Approved -> C.Good to C.Text
        w is WatchAsk.Reaching || w is WatchAsk.Waiting -> accent to C.Text
        w is WatchAsk.Fallback && w.why == WatchAsk.Why.DENIED -> C.Bad to C.Text
        else -> C.Warn to C.Text
    }
    Row(Modifier.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.07f)).padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Ico.get("watch"), null, tint = dot, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = T.small, color = fg, textAlign = TextAlign.Center)
    }
}

/** A watch glyph with soft rings breathing out from it. */
@Composable
private fun WatchWaiting(accent: Color, live: Boolean) {
    val t = if (live) rememberInfiniteTransition(label = "wait").animateFloat(0f, 1f,
        infiniteRepeatable(tween(2200, easing = LinearEasing)), label = "ring").value else 0.35f
    Box(Modifier.size(150.dp).drawBehind {
        for (k in 0..2) {
            val p = (t + k / 3f) % 1f
            drawCircle(accent.copy(alpha = (1f - p) * 0.35f), radius = size.minDimension * (0.28f + 0.22f * p), style = Stroke(width = 2.dp.toPx()))
        }
    }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(78.dp).clip(CircleShape).background(accent.copy(alpha = 0.16f)).border(1.dp, accent.copy(alpha = 0.4f), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(Ico.get("watch"), null, tint = accent, modifier = Modifier.size(36.dp))
        }
    }
}
