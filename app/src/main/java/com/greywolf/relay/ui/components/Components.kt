package com.greywolf.relay.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.greywolf.relay.ui.theme.*

val CardShape = RoundedCornerShape(20.dp)

@Composable
fun RCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(16.dp),
    color: Color = C.Surface,
    border: Color = C.LineSoft,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed) 0.985f else 1f, Motion.spring(), label = "card")
    var m = modifier.graphicsLayer { scaleX = sc; scaleY = sc }.clip(CardShape).background(color).border(1.dp, border, CardShape)
    if (onClick != null) m = m.clickable(src, ripple(color = C.Text), onClick = onClick)
    Column(m.padding(padding), content = content)
}

enum class BtnKind { Primary, Tonal, Ghost, Danger }

@Composable
fun Btn(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: BtnKind = BtnKind.Primary,
    icon: String? = null,
    enabled: Boolean = true,
    height: Dp = 46.dp,
) {
    val (bg, fg) = when (kind) {
        BtnKind.Primary -> C.Accent to C.AccentInk
        BtnKind.Tonal -> C.Raised to C.Text
        BtnKind.Ghost -> Color.Transparent to C.Accent
        BtnKind.Danger -> C.BadSoft to C.Bad
    }
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val sc by animateFloatAsState(if (pressed) 0.96f else 1f, Motion.spring(), label = "btn")
    val haptic = LocalHapticFeedback.current
    Row(
        modifier.height(height).graphicsLayer { scaleX = sc; scaleY = sc; alpha = if (enabled) 1f else 0.4f }
            .clip(CircleShape).background(bg)
            .then(if (kind == BtnKind.Tonal) Modifier.border(1.dp, C.Line, CircleShape) else Modifier)
            .clickable(src, ripple(color = fg), enabled = enabled, role = Role.Button) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick()
            }
            .padding(horizontal = if (kind == BtnKind.Ghost) 10.dp else 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { Icon(Ico.get(icon), null, tint = fg, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = T.button, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Round icon-only button (top bars, row menus). */
@Composable
fun IconBtn(icon: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = C.Sub, size: Dp = 40.dp, desc: String? = null) {
    Box(
        modifier.size(size).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(Ico.get(icon), desc, tint = tint, modifier = Modifier.size(20.dp)) }
}

enum class Tone { Accent, Warn, Neutral, Bad, Good }

@Composable
fun Chip(text: String, tone: Tone = Tone.Neutral, modifier: Modifier = Modifier, icon: String? = null, onClick: (() -> Unit)? = null) {
    val (bg, fg) = when (tone) {
        Tone.Accent -> C.AccentSoft to C.Accent
        Tone.Warn -> C.WarnSoft to C.Warn
        Tone.Bad -> C.BadSoft to C.Bad
        Tone.Good -> Color(0x1F8FE3B6) to C.Good
        Tone.Neutral -> C.Raised to C.Sub
    }
    Row(
        modifier.clip(CircleShape).background(bg).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(Ico.get(icon), null, tint = fg, modifier = Modifier.size(13.dp)); Spacer(Modifier.width(5.dp)) }
        Text(text, style = T.small, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A clean switch: accent track when on, quiet grey when off. */
@Composable
fun Toggle(on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val track by animateColorAsState(if (on) C.Accent else C.Faint, Motion.tween(180), label = "trk")
    val x by animateDpAsState(if (on) 20.dp else 0.dp, Motion.spring(), label = "knob")
    val haptic = LocalHapticFeedback.current
    Box(
        modifier.size(46.dp, 26.dp).clip(CircleShape).background(track)
            .clickable(role = Role.Switch) { haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onChange(!on) }
            .padding(3.dp),
    ) {
        Box(Modifier.offset(x = x).size(20.dp).clip(CircleShape).background(if (on) C.AccentInk else C.Sub))
    }
}

@Composable
fun IconTile(icon: String, modifier: Modifier = Modifier, size: Dp = 40.dp, tint: Color = C.Sub, bg: Color = C.Raised) {
    Box(modifier.size(size).clip(RoundedCornerShape(size * 0.32f)).background(bg), contentAlignment = Alignment.Center) {
        Icon(Ico.get(icon), null, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), style = T.label, color = C.Muted, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier.fillMaxWidth().statusBarsPadding().height(60.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconBtn("back", onBack, tint = C.Text, desc = "Back") else Spacer(Modifier.width(12.dp))
        Text(title, style = T.title, modifier = Modifier.weight(1f).padding(start = 4.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
fun Progress(fraction: Float, modifier: Modifier = Modifier) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), Motion.spring(), label = "prog")
    Box(modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(C.Raised)) {
        Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(CircleShape).background(C.Accent))
    }
}

/** Single-line text field in Relay's style. */
@Composable
fun Field(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    style: TextStyle = T.body,
    leading: String? = null,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
) {
    Row(
        modifier.clip(RoundedCornerShape(14.dp)).background(C.Raised).border(1.dp, C.Line, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = if (singleLine) 13.dp else 12.dp),
        verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
    ) {
        if (leading != null) { Icon(Ico.get(leading), null, tint = C.Muted, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(10.dp)) }
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, style = style, color = C.Muted, maxLines = 1)
            BasicTextField(value, onChange, singleLine = singleLine, textStyle = style.copy(color = C.Text), cursorBrush = SolidColor(C.Accent),
                keyboardOptions = keyboard, minLines = if (singleLine) 1 else 3, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Choice chips that wrap. */
@Composable
fun ChoiceRow(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (v, label) ->
            val on = v == selected
            Box(
                Modifier.clip(CircleShape).background(if (on) C.AccentSoft else C.Raised)
                    .border(1.dp, if (on) C.Accent.copy(alpha = 0.6f) else C.Line, CircleShape)
                    .clickable(role = Role.RadioButton) { onSelect(v) }.padding(horizontal = 14.dp, vertical = 9.dp),
            ) { Text(label, style = T.bodyStrong, color = if (on) C.Accent else C.Sub) }
        }
    }
}

data class NavItem(val label: String, val icon: String)

@Composable
fun BottomNav(items: List<NavItem>, selected: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().background(C.Bg)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(C.LineSoft))
        Row(Modifier.fillMaxWidth().navigationBarsPadding().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
            items.forEachIndexed { i, it ->
                val on = i == selected
                val tint by animateColorAsState(if (on) C.Text else C.Muted, Motion.tween(160), label = "nav")
                Column(
                    Modifier.weight(1f).fillMaxHeight().clickable(role = Role.Tab) { onSelect(i) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.clip(CircleShape).background(if (on) C.Raised else Color.Transparent).padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Icon(Ico.get(it.icon), it.label, tint = tint, modifier = Modifier.size(21.dp))
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(it.label, style = T.small, color = tint)
                }
            }
        }
    }
}

/** A row inside a settings-style card. */
@Composable
fun ListRow(
    title: String,
    sub: String? = null,
    icon: String? = null,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = { if (onClick != null) Icon(Ico.get("chevron"), null, tint = C.Muted, modifier = Modifier.size(18.dp)) },
) {
    Row(
        modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { IconTile(icon, size = 36.dp); Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = T.bodyStrong)
            if (sub != null) Text(sub, style = T.small, color = C.Muted, modifier = Modifier.padding(top = 2.dp))
        }
        if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
    }
}

@Composable
fun Divider(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(C.LineSoft))
