package com.greywolf.relay.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.greywolf.relay.core.*
import com.greywolf.relay.engine.Perms
import com.greywolf.relay.ui.components.*
import com.greywolf.relay.ui.theme.*

data class RuleRow(val rule: Rule, val missing: List<Perm>)

val Tabs = listOf(NavItem("Rules", "bolt"), NavItem("Activity", "pulse"), NavItem("Settings", "settings"))

// ============================ Rules ============================

@Composable
fun RulesScreen(
    rows: List<RuleRow>,
    engineOn: Boolean,
    setupLeft: Int,
    now: Long,
    onToggle: (String, Boolean) -> Unit,
    onOpen: (String) -> Unit,
    onNew: () -> Unit,
    onSetup: () -> Unit,
    banner: @Composable () -> Unit = {},
) {
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 110.dp)) {
            item {
                Column(Modifier.statusBarsPadding().padding(top = 22.dp, bottom = 18.dp)) {
                    Text("Relay", style = T.display)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(if (engineOn) C.Good else C.Faint))
                        Spacer(Modifier.width(8.dp))
                        val on = rows.count { it.rule.enabled }
                        Text(
                            if (!engineOn) "Paused · rules won't run" else if (rows.isEmpty()) "Ready when you are" else "Watching · $on of ${rows.size} rules on",
                            style = T.small, color = C.Sub,
                        )
                    }
                }
            }
            item { banner() }
            if (setupLeft > 0) item {
                RCard(Modifier.fillMaxWidth().padding(bottom = 12.dp), onClick = onSetup, color = C.Surface, border = C.Line) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconTile("shield", tint = C.Accent, bg = C.AccentSoft)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Finish setup", style = T.bodyStrong)
                            Text("$setupLeft permission${if (setupLeft == 1) "" else "s"} your rules need", style = T.small, color = C.Muted)
                        }
                        Icon(Ico.get("chevron"), null, tint = C.Muted, modifier = Modifier.size(18.dp))
                    }
                }
            }
            if (rows.isEmpty()) item { EmptyRules(onNew) }
            items(rows, key = { it.rule.id }) { row ->
                RuleCard(row, now, { onToggle(row.rule.id, it) }, { onOpen(row.rule.id) }, Modifier.padding(bottom = 12.dp).animateItem())
            }
        }
        if (rows.isNotEmpty()) Btn("New rule", onNew, Modifier.align(Alignment.BottomEnd).padding(20.dp).navigationBarsPadding(), icon = "plus", height = 52.dp)
    }
}

@Composable
fun RuleCard(row: RuleRow, now: Long, onToggle: (Boolean) -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val r = row.rule
    val a by animateFloatAsState(if (r.enabled) 1f else 0.55f, Motion.tween(200), label = "dim")
    RCard(modifier.fillMaxWidth(), onClick = onOpen, padding = PaddingValues(start = 16.dp, end = 14.dp, top = 16.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            IconTile(r.icon, tint = if (r.enabled) C.Accent else C.Muted, bg = if (r.enabled) C.AccentSoft else C.Raised)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).graphicsAlpha(a)) {
                Text(r.name, style = T.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Text(Summary.rule(r), style = T.small, color = C.Sub, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(12.dp))
            Toggle(r.enabled, onToggle)
        }
        FlowRow(Modifier.padding(start = 54.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val shorts = row.missing.mapNotNull { Perms.info[it]?.short }.distinct()
            if (shorts.isNotEmpty()) {
                Chip("Needs ${shorts.first()}" + if (shorts.size > 1) " +${shorts.size - 1}" else "", Tone.Warn, icon = "warn")
            } else if (incomplete(r)) {
                Chip("Finish setting up", Tone.Warn, icon = "edit")
            }
            Text(if (r.lastRunAt > 0) "Ran ${Fmt.ago(now, r.lastRunAt)}" else "Hasn't run yet", style = T.small, color = C.Muted, maxLines = 1,
                modifier = Modifier.align(Alignment.CenterVertically))
        }
    }
}

fun incomplete(r: Rule) = r.triggers.isEmpty() || r.actions.isEmpty() || r.allBlocks().any { Catalog.missing(it).isNotEmpty() }

private fun Modifier.graphicsAlpha(a: Float) = this.graphicsLayer { alpha = a }

@Composable
private fun EmptyRules(onNew: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        IconTile("bolt", size = 64.dp, tint = C.Accent, bg = C.AccentSoft)
        Spacer(Modifier.height(18.dp))
        Text("No rules yet", style = T.h1)
        Text("A rule is: when something happens, if it's the right moment, then do things.", style = T.body, color = C.Sub,
            modifier = Modifier.padding(top = 8.dp, start = 12.dp, end = 12.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(22.dp))
        Btn("Create a rule", onNew, icon = "plus")
    }
}

/** "New rule": blank or one of the starter templates. */
@Composable
fun NewRuleSheet(onBlank: () -> Unit, onTemplate: (Template) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
        Text("New rule", style = T.h1)
        Text("Start blank or from a template. You can change everything.", style = T.small, color = C.Muted, modifier = Modifier.padding(top = 4.dp, bottom = 16.dp))
        RCard(Modifier.fillMaxWidth(), onClick = onBlank, padding = PaddingValues(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile("plus", tint = C.AccentInk, bg = C.Accent)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text("Blank rule", style = T.bodyStrong)
                    Text("Build it block by block", style = T.small, color = C.Muted)
                }
            }
        }
        SectionLabel("Templates", Modifier.padding(top = 14.dp))
        RCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
            Templates.all.forEachIndexed { i, t ->
                if (i > 0) Divider(Modifier.padding(start = 66.dp))
                ListRow(t.name, t.blurb, t.icon, onClick = { onTemplate(t) })
            }
        }
    }
}

// ============================ Activity (run log) ============================

@Composable
fun ActivityScreen(entries: List<LogEntry>, now: Long, onClear: () -> Unit) {
    var open by remember { mutableStateOf<Int?>(0) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
        item {
            Row(Modifier.statusBarsPadding().padding(top = 22.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Activity", style = T.display, modifier = Modifier.weight(1f))
                if (entries.isNotEmpty()) Btn("Clear", onClear, kind = BtnKind.Ghost, height = 36.dp)
            }
            Text("Every time a rule wakes up: what happened and why.", style = T.small, color = C.Sub, modifier = Modifier.padding(bottom = 18.dp))
        }
        if (entries.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                IconTile("pulse", size = 56.dp)
                Text("Nothing yet", style = T.title, modifier = Modifier.padding(top = 14.dp))
                Text("Runs and skips show up here.", style = T.small, color = C.Muted, modifier = Modifier.padding(top = 4.dp))
            }
        }
        items(entries.size) { i ->
            val e = entries[i]
            LogCard(e, now, open == i, { open = if (open == i) null else i }, Modifier.padding(bottom = 10.dp))
        }
    }
}

@Composable
fun LogCard(e: LogEntry, now: Long, expanded: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val (icon, tint, word) = when (e.outcome) {
        Outcome.RAN -> Triple("check", C.Good, "Ran")
        Outcome.TEST -> Triple("play", C.Accent, "Test run")
        Outcome.SKIPPED -> Triple("skip", C.Muted, "Skipped")
        Outcome.FAILED -> Triple("warn", C.Bad, "Failed")
    }
    val partial = e.outcome == Outcome.RAN && e.lines.any { it.trimStart().startsWith("✗") && it.contains(": ") }
    RCard(modifier.fillMaxWidth().animateContentSize(Motion.spring()), onClick = onClick, padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconTile(icon, size = 34.dp, tint = tint)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(e.ruleName, style = T.bodyStrong, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("$word${if (partial) " with errors" else ""}" + (if (e.cause.equals(word, true)) "" else " · ${e.cause}"), style = T.small, color = C.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Text(Fmt.ago(now, e.at), style = T.small, color = C.Muted)
            Icon(Ico.get("down"), null, tint = C.Muted, modifier = Modifier.padding(start = 4.dp).size(16.dp).rotate(if (expanded) 180f else 0f))
        }
        AnimatedVisibility(expanded && e.lines.isNotEmpty()) {
            Column(Modifier.padding(start = 46.dp, top = 10.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.Bg).padding(12.dp)) {
                e.lines.forEach { l ->
                    if (l == "—") { Box(Modifier.padding(vertical = 7.dp).fillMaxWidth().height(1.dp).background(C.Line)); return@forEach }
                    val t = l.trimStart()
                    val c = when {
                        t.startsWith("✓") -> C.Sub
                        t.startsWith("✗") && t.contains(": ") -> C.Bad     // an action that failed
                        t.startsWith("✗") -> C.Muted                        // a condition that didn't hold
                        else -> C.Muted
                    }
                    Text(l, style = T.mono, color = c)
                }
            }
        }
    }
}

// ============================ Settings ============================

data class SettingsUi(
    val engineOn: Boolean,
    val granted: Int,
    val total: Int,
    val batteryOk: Boolean,
    val updatesSummary: String,
    val vars: Map<String, String>,
    val version: String,
    val watch: String = "",
    val watchAttention: Boolean = false,
)

@Composable
fun SettingsScreen(s: SettingsUi, onEngine: (Boolean) -> Unit, onPerms: () -> Unit, onBattery: () -> Unit, onUpdates: () -> Unit, onClearVars: () -> Unit,
                   onWatch: () -> Unit = {}, oneUse: String = "", onOneUse: () -> Unit = {}) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp)) {
        item { Text("Settings", style = T.display, modifier = Modifier.statusBarsPadding().padding(top = 22.dp, bottom = 20.dp)) }
        item {
            RCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                ListRow("Relay engine", if (s.engineOn) "Watching for your triggers" else "Paused: no rule runs on its own", "pulse",
                    trailing = { Toggle(s.engineOn, onEngine) })
            }
            Spacer(Modifier.height(18.dp))
        }
        item {
            SectionLabel("Phone access")
            RCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                ListRow("Permissions", "${s.granted} of ${s.total} granted · step-by-step", "shield", onClick = onPerms)
                Divider(Modifier.padding(start = 66.dp))
                ListRow("Keep Relay running", if (s.batteryOk) "Battery: unrestricted" else "OnePlus may stop Relay in the background", "battery", onClick = onBattery,
                    trailing = { if (!s.batteryOk) Chip("Fix", Tone.Warn) else Icon(Ico.get("chevron"), null, tint = C.Muted, modifier = Modifier.size(18.dp)) })
            }
            Spacer(Modifier.height(18.dp))
        }
        item {
            SectionLabel("Lock screen")
            RCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                ListRow("One-use PINs", oneUse, "lock", onClick = onOneUse)
            }
            Spacer(Modifier.height(18.dp))
        }
        item {
            SectionLabel("Watch")
            RCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                ListRow("Watch", s.watch.ifBlank { "Pair your watch" }, "watch", onClick = onWatch,
                    trailing = { if (s.watchAttention) Chip("Update", Tone.Accent) else Icon(Ico.get("chevron"), null, tint = C.Muted, modifier = Modifier.size(18.dp)) })
            }
            Spacer(Modifier.height(18.dp))
        }
        item {
            SectionLabel("Updates")
            RCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                ListRow("Updates (Uplink)", s.updatesSummary, "antenna", onClick = onUpdates)
            }
            Spacer(Modifier.height(18.dp))
        }
        item {
            SectionLabel("Variables", trailing = { if (s.vars.isNotEmpty()) Text("Clear all", style = T.small, color = C.Accent, modifier = Modifier.clickable(onClick = onClearVars).padding(4.dp)) })
            RCard(Modifier.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                if (s.vars.isEmpty()) Text("Rules can store values with “Set variable” and use them as {name} in messages and conditions.", style = T.small, color = C.Muted)
                s.vars.entries.sortedBy { it.key }.forEach { (k, v) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                        Text(k, style = T.mono, color = C.Sub, modifier = Modifier.weight(1f))
                        Text(v.take(40), style = T.mono, color = C.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
        }
        item {
            Text("Relay ${s.version} · rules and logs stay on this phone. Relay only goes online to check for updates and for HTTP actions you add.",
                style = T.small, color = C.Muted, modifier = Modifier.padding(horizontal = 4.dp))
        }
    }
}

@Composable
fun Dot(color: Color, modifier: Modifier = Modifier) = Box(modifier.size(6.dp).clip(CircleShape).background(color))
