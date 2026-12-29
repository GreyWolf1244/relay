package com.greywolf.relay.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.greywolf.relay.ui.components.Ico
import com.greywolf.relay.ui.theme.*
import kotlinx.coroutines.delay
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * Relay's PIN lock. [onSubmit] returns null when the PIN was right (the overlay then goes away) or a message.
 * Emergency call is always on screen. [clock] is injectable for screenshots.
 */
@Composable
fun LockScreen(
    message: String,
    unlocksAt: Long,
    onSubmit: (String) -> String?,
    onEmergency: () -> Unit,
    clock: () -> LocalTime = { LocalTime.now() },
    initialDigits: String = "",
    live: Boolean = true,
) {
    var digits by remember { mutableStateOf(initialDigits) }
    var error by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableStateOf(clock()) }
    val shake = remember { Animatable(0f) }
    val haptic = LocalHapticFeedback.current
    if (live) LaunchedEffect(Unit) { while (true) { delay(15_000); now = clock() } }
    LaunchedEffect(error) {
        if (error != null) {
            shake.snapTo(0f)
            for (x in listOf(18f, -14f, 10f, -6f, 0f)) shake.animateTo(x, spring(dampingRatio = 0.4f, stiffness = 2200f))
        }
    }

    Column(Modifier.fillMaxSize().background(C.Bg).systemBarsPadding().padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(0.6f))
        Box(Modifier.size(52.dp).clip(CircleShape).background(C.AccentSoft), contentAlignment = Alignment.Center) {
            Icon(Ico.get("lock"), null, tint = C.Accent, modifier = Modifier.size(24.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(now.format(DateTimeFormatter.ofPattern("h:mm")), style = T.display.copy(fontSize = 56.sp, letterSpacing = (-2).sp))
        Text(message, style = T.title, color = C.Sub, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
        if (unlocksAt > 0) {
            val t = java.time.Instant.ofEpochMilli(unlocksAt).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
            Text("Unlocks by itself at ${t.format(DateTimeFormatter.ofPattern("h:mm a"))}", style = T.small, color = C.Muted, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(30.dp))
        Row(Modifier.graphicsLayer { translationX = shake.value }, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val n = maxOf(4, digits.length)
            repeat(n) { i ->
                val filled = i < digits.length
                Box(Modifier.size(13.dp).clip(CircleShape).background(if (filled) C.Text else C.Bg).border(1.5.dp, if (filled) C.Text else C.Faint, CircleShape))
            }
        }
        Text(error ?: " ", style = T.small, color = C.Bad, modifier = Modifier.padding(top = 12.dp))
        Spacer(Modifier.weight(0.4f))
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "⌫")
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            keys.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                    row.forEach { k ->
                        Box(
                            Modifier.size(72.dp).clip(CircleShape).background(if (k.isEmpty() || k == "⌫") C.Bg else C.Surface)
                                .then(if (k.isEmpty()) Modifier else Modifier.clickable(role = Role.Button) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    error = null
                                    if (k == "⌫") digits = digits.dropLast(1) else if (digits.length < 12) digits += k
                                }),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (k == "⌫") Icon(Ico.get("back"), "Delete", tint = C.Sub, modifier = Modifier.size(22.dp))
                            else Text(k, style = T.display.copy(fontSize = 28.sp, letterSpacing = 0.sp))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Emergency call", style = T.bodyStrong, color = C.Bad,
                modifier = Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onEmergency).padding(horizontal = 14.dp, vertical = 12.dp))
            Spacer(Modifier.weight(1f))
            Text("Unlock", style = T.bodyStrong, color = if (digits.length >= 4) C.Accent else C.Faint,
                modifier = Modifier.clip(CircleShape).clickable(enabled = digits.length >= 4, role = Role.Button) {
                    val r = onSubmit(digits)
                    if (r != null) { error = r; digits = ""; haptic.performHapticFeedback(HapticFeedbackType.LongPress) }
                }.padding(horizontal = 14.dp, vertical = 12.dp))
        }
        Spacer(Modifier.height(10.dp))
    }
}
