package com.greywolf.relay.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.greywolf.relay.core.*
import com.greywolf.relay.engine.Perms
import com.greywolf.relay.ui.components.*
import com.greywolf.relay.ui.theme.*

/** Everything the editor can ask for. The ViewModel applies it to the draft rule and autosaves. */
class EditorCallbacks(
    val onBack: () -> Unit = {},
    val onRename: (String) -> Unit = {},
    val onEnabled: (Boolean) -> Unit = {},
    val onTest: () -> Unit = {},
    val onDuplicate: () -> Unit = {},
    val onShortcut: () -> Unit = {},
    val onDelete: () -> Unit = {},
    val onGrant: () -> Unit = {},
    val onAddTrigger: () -> Unit = {},
    val onAddCondition: (groupUid: String) -> Unit = {},
    val onAddGroup: (groupUid: String) -> Unit = {},
    val onAddAction: (StepSlot) -> Unit = {},
    val onEdit: (uid: String) -> Unit = {},
    val onRemove: (uid: String) -> Unit = {},
    val onNot: (uid: String) -> Unit = {},
    val onGroupMode: (uid: String, all: Boolean) -> Unit = { _, _ -> },
    val onMove: (uid: String, delta: Int) -> Unit = { _, _ -> },
)

@Composable
fun EditorScreen(rule: Rule, missing: List<Perm>, cb: EditorCallbacks) {
    Column(Modifier.fillMaxSize().background(C.Bg)) {
        TopBar("", cb.onBack) {
            Btn("Test run", cb.onTest, kind = BtnKind.Tonal, icon = "play", height = 38.dp)
            Spacer(Modifier.width(4.dp))
            var menu by remember { mutableStateOf(false) }
            Box {
                IconBtn("more", { menu = true }, tint = C.Text, desc = "More")
                DropdownMenu(menu, { menu = false }, Modifier.background(C.Raised)) {
                    MenuItem("Duplicate", "copy") { menu = false; cb.onDuplicate() }
                    MenuItem("Add to home screen", "home") { menu = false; cb.onShortcut() }
                    MenuItem("Delete rule", "trash", C.Bad) { menu = false; cb.onDelete() }
                }
            }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 40.dp).navigationBarsPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    if (rule.name.isEmpty()) Text("Name this rule", style = T.h1, color = C.Muted)
                    BasicTextField(rule.name, cb.onRename, textStyle = T.h1, singleLine = true, cursorBrush = SolidColor(C.Accent), modifier = Modifier.fillMaxWidth())
                }
                Spacer(Modifier.width(12.dp))
                Toggle(rule.enabled, cb.onEnabled)
            }
            SentenceCard(rule, Modifier.padding(top = 14.dp))
            if (missing.isNotEmpty()) {
                RCard(Modifier.fillMaxWidth().padding(top = 12.dp), color = C.WarnSoft, border = Color.Transparent, onClick = cb.onGrant, padding = PaddingValues(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Ico.get("warn"), null, tint = C.Warn, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("Needs " + missing.joinToString(", ") { Perms.info[it]?.title ?: it.name }, style = T.small, color = C.Warn, modifier = Modifier.weight(1f))
                        Text("Grant", style = T.bodyStrong, color = C.Warn)
                    }
                }
            }

            // ---- WHEN ----
            Section("When", "any of these happens", Modifier.padding(top = 26.dp))
            Column(Modifier.animateContentSize(Motion.spring()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rule.triggers.forEach { t ->
                    BlockRow(t, onClick = { cb.onEdit(t.uid) }) {
                        MenuItem("Edit", "edit") { it(); cb.onEdit(t.uid) }
                        MenuItem("Remove", "trash", C.Bad) { it(); cb.onRemove(t.uid) }
                    }
                }
                AddRow(if (rule.triggers.isEmpty()) "Add a trigger" else "Or when…", cb.onAddTrigger)
            }

            // ---- IF ----
            Section("If", if (rule.condition.children.isEmpty()) "optional: only when the moment is right" else "these hold right then", Modifier.padding(top = 26.dp))
            GroupView(rule.condition, root = true, cb = cb)

            // ---- THEN ----
            Section("Then", "do these, in order", Modifier.padding(top = 26.dp))
            Steps(rule.actions, StepSlot(), cb, depth = 0)
        }
    }
}

@Composable
private fun Section(title: String, caption: String, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.Bottom) {
        Text(title, style = T.title.copy(color = C.Accent))
        Spacer(Modifier.width(10.dp))
        Text(caption, style = T.small, color = C.Muted, modifier = Modifier.padding(bottom = 1.dp))
    }
}

/** The rule as one sentence, keywords in the accent colour. */
@Composable
fun SentenceCard(rule: Rule, modifier: Modifier = Modifier) {
    val text = buildAnnotatedString {
        val kw = SpanStyle(color = C.Accent)
        if (rule.triggers.isEmpty()) withStyle(SpanStyle(color = C.Muted)) { append("Add a trigger to start") } else {
            withStyle(kw) { append("When ") }
            rule.triggers.forEachIndexed { i, t ->
                if (i > 0) withStyle(kw) { append(" or ") }
                append(Catalog.sentence(t))
            }
        }
        Summary.condition(rule.condition)?.let { withStyle(kw) { append("  ·  if ") }; append(it) }
        withStyle(kw) { append("  ·  then ") }
        if (rule.actions.isEmpty()) withStyle(SpanStyle(color = C.Muted)) { append("…") } else append(Summary.actions(rule.actions))
    }
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Surface).padding(horizontal = 16.dp, vertical = 13.dp)) {
        Text(text, style = T.body.copy(color = C.Sub))
    }
}

@Composable
fun MenuItem(text: String, icon: String, color: Color = C.Text, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text, style = T.body, color = color) },
        leadingIcon = { Icon(Ico.get(icon), null, tint = color, modifier = Modifier.size(18.dp)) },
        onClick = onClick,
    )
}

/** One block as a readable row. [menu] gets a close() lambda. */
@Composable
fun BlockRow(
    b: Block,
    modifier: Modifier = Modifier,
    negate: Boolean = false,
    index: Int? = null,
    onClick: () -> Unit,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    val def = b.def
    val missing = Catalog.missing(b)
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.Surface).border(1.dp, C.LineSoft, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick).padding(start = 12.dp, top = 11.dp, bottom = 11.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index != null) {
            Text("$index", style = T.small, color = C.Muted, modifier = Modifier.width(18.dp))
        }
        IconTile(def?.icon ?: "bolt", size = 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(buildAnnotatedString {
                if (negate) withStyle(SpanStyle(color = C.Warn)) { append("NOT ") }
                append(Catalog.sentence(b).replaceFirstChar { it.uppercase() })
            }, style = T.bodyStrong, maxLines = 2, overflow = TextOverflow.Ellipsis)
            when {
                missing.isNotEmpty() -> Text(missingHint(missing.first()), style = T.small, color = C.Warn)
                def?.limitation != null -> Text("Limited by Android", style = T.small, color = C.Muted)
                else -> Text(subtitle(b), style = T.small, color = C.Muted, maxLines = 1)
            }
        }
        var open by remember { mutableStateOf(false) }
        Box {
            IconBtn("more", { open = true }, size = 36.dp, desc = "Options")
            DropdownMenu(open, { open = false }, Modifier.background(C.Raised)) { menu { open = false } }
        }
    }
}

/** The block's type name, or its category when the sentence already says the same thing ("Charging" / "Charging"). */
fun subtitle(b: Block): String {
    val d = b.def ?: return b.type
    val first = { s: String -> s.lowercase().split(' ', '-').firstOrNull { it.isNotBlank() } ?: "" }
    return if (first(d.title) == first(Catalog.sentence(b))) d.cat.label else d.title
}

fun missingHint(p: Param) = when (p.kind) {
    PKind.BtDevice -> "Pick a device"
    PKind.App -> "Pick an app"
    PKind.Pin -> "Set a PIN"
    PKind.Ssid -> "Pick a network"
    else -> "Set ${p.label.lowercase()}"
}

@Composable
private fun AddRow(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, small: Boolean = false) {
    val dash = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 8f)) }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .drawBehind { drawRoundRect(C.Faint, style = Stroke(width = 1.5f, pathEffect = dash), cornerRadius = CornerRadius(16.dp.toPx())) }
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = if (small) 10.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Ico.get("plus"), null, tint = C.Accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = T.bodyStrong, color = C.Accent)
    }
}

/** A condition group: ALL / ANY switch, NOT, its children (leaves and nested groups), add buttons. */
@Composable
private fun GroupView(g: Cond.Group, root: Boolean, cb: EditorCallbacks, modifier: Modifier = Modifier) {
    val showHeader = !root || g.children.size > 1 || g.negate
    val inner = @Composable {
        Column(Modifier.animateContentSize(Motion.spring()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (showHeader) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 2.dp)) {
                MiniSeg(listOf("All", "Any"), if (g.all) 0 else 1) { cb.onGroupMode(g.uid, it == 0) }
                Spacer(Modifier.width(8.dp))
                Text(if (g.all) "must be true" else "is enough", style = T.small, color = C.Muted, modifier = Modifier.weight(1f))
                if (g.negate) Chip("NOT", Tone.Warn, onClick = { cb.onNot(g.uid) })
                var open by remember { mutableStateOf(false) }
                Box {
                    IconBtn("more", { open = true }, size = 34.dp, desc = "Group options")
                    DropdownMenu(open, { open = false }, Modifier.background(C.Raised)) {
                        MenuItem(if (g.negate) "Remove NOT" else "Invert (NOT)", "not") { open = false; cb.onNot(g.uid) }
                        if (!root) MenuItem("Remove group", "trash", C.Bad) { open = false; cb.onRemove(g.uid) }
                    }
                }
            }
            g.children.forEach { c ->
                when (c) {
                    is Cond.Leaf -> BlockRow(c.block, negate = c.negate, onClick = { cb.onEdit(c.uid) }) { close ->
                        MenuItem("Edit", "edit") { close(); cb.onEdit(c.uid) }
                        MenuItem(if (c.negate) "Remove NOT" else "Invert (NOT)", "not") { close(); cb.onNot(c.uid) }
                        MenuItem("Remove", "trash", C.Bad) { close(); cb.onRemove(c.uid) }
                    }
                    is Cond.Group -> GroupView(c, root = false, cb = cb)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AddRow(if (g.children.isEmpty() && root) "Add a condition" else "Condition", { cb.onAddCondition(g.uid) }, Modifier.weight(1f), small = !root || g.children.isNotEmpty())
                if (root || g.children.isNotEmpty()) AddRow("Group", { cb.onAddGroup(g.uid) }, Modifier.weight(0.72f), small = true)
            }
        }
    }
    if (root) Box(modifier) { inner() } else Box(
        modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.Bg).border(1.dp, C.Line, RoundedCornerShape(18.dp)).padding(10.dp)
    ) { inner() }
}

@Composable
fun MiniSeg(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.clip(CircleShape).background(C.Raised).padding(3.dp)) {
        options.forEachIndexed { i, o ->
            val on = i == selected
            Box(Modifier.clip(CircleShape).background(if (on) C.Accent else Color.Transparent).clickable { onSelect(i) }.padding(horizontal = 12.dp, vertical = 5.dp)) {
                Text(o, style = T.small, color = if (on) C.AccentInk else C.Sub)
            }
        }
    }
}

@Composable
private fun Steps(steps: List<Step>, slot: StepSlot, cb: EditorCallbacks, depth: Int) {
    Column(Modifier.animateContentSize(Motion.spring()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        steps.forEachIndexed { i, s ->
            when (s) {
                is Step.Do -> BlockRow(s.block, index = if (depth == 0) i + 1 else null, onClick = { cb.onEdit(s.uid) }) { close ->
                    MenuItem("Edit", "edit") { close(); cb.onEdit(s.uid) }
                    if (i > 0) MenuItem("Move up", "up") { close(); cb.onMove(s.uid, -1) }
                    if (i < steps.size - 1) MenuItem("Move down", "down") { close(); cb.onMove(s.uid, 1) }
                    MenuItem("Remove", "trash", C.Bad) { close(); cb.onRemove(s.uid) }
                }
                is Step.If -> IfCard(s, if (depth == 0) i + 1 else null, i > 0, i < steps.size - 1, cb, depth)
            }
        }
        AddRow(if (depth == 0) (if (steps.isEmpty()) "Add an action" else "Then…") else "Action", { cb.onAddAction(slot) }, small = depth > 0)
    }
}

@Composable
private fun IfCard(s: Step.If, index: Int?, canUp: Boolean, canDown: Boolean, cb: EditorCallbacks, depth: Int) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(C.Surface).border(1.dp, C.Line, RoundedCornerShape(18.dp)).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (index != null) Text("$index", style = T.small, color = C.Muted, modifier = Modifier.width(18.dp))
            IconTile("branch", size = 32.dp, tint = C.Accent, bg = C.AccentSoft)
            Spacer(Modifier.width(10.dp))
            Text("If / Else", style = T.bodyStrong, modifier = Modifier.weight(1f))
            var open by remember { mutableStateOf(false) }
            Box {
                IconBtn("more", { open = true }, size = 34.dp, desc = "If options")
                DropdownMenu(open, { open = false }, Modifier.background(C.Raised)) {
                    if (canUp) MenuItem("Move up", "up") { open = false; cb.onMove(s.uid, -1) }
                    if (canDown) MenuItem("Move down", "down") { open = false; cb.onMove(s.uid, 1) }
                    MenuItem("Remove", "trash", C.Bad) { open = false; cb.onRemove(s.uid) }
                }
            }
        }
        Text("IF", style = T.label, color = C.Muted, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
        GroupView(s.cond, root = true, cb = cb)
        Text("THEN", style = T.label, color = C.Muted, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
        Steps(s.then, StepSlot(s.uid, false), cb, depth + 1)
        Text("ELSE", style = T.label, color = C.Muted, modifier = Modifier.padding(top = 12.dp, bottom = 6.dp))
        Steps(s.otherwise, StepSlot(s.uid, true), cb, depth + 1)
    }
}
