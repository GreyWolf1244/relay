package com.greywolf.relay.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.greywolf.relay.core.*
import com.greywolf.relay.ui.components.*
import com.greywolf.relay.ui.theme.*

/** What the picker hands back: a catalog block or the structural If / Else. */
sealed interface Picked {
    data class Def(val def: BlockDef) : Picked
    data object IfElse : Picked
}

/**
 * The searchable, categorised block picker (bottom-sheet content). [granted] lets it mark blocks that will need a
 * permission first.
 */
@Composable
fun BlockPicker(kind: Kind, granted: Map<Perm, Boolean>, onPick: (Picked) -> Unit, modifier: Modifier = Modifier, initialQuery: String = "") {
    var query by remember { mutableStateOf(initialQuery) }
    var cat by remember { mutableStateOf<Cat?>(null) }
    val defs = remember(query, cat) { Catalog.search(kind, query).filter { cat == null || it.cat == cat } }
    val cats = remember(kind) { Catalog.of(kind).map { it.cat }.distinct() }
    val showIf = kind == Kind.ACTION && (cat == null || cat == Cat.LOGIC) && ("if else branch condition".contains(query.trim().lowercase()) || query.isBlank())
    Column(modifier.fillMaxWidth()) {
        Text(
            when (kind) { Kind.TRIGGER -> "Add a trigger"; Kind.CONDITION -> "Add a condition"; Kind.ACTION -> "Add an action" },
            style = T.h1, modifier = Modifier.padding(horizontal = 20.dp),
        )
        Text(
            when (kind) { Kind.TRIGGER -> "What should start this rule?"; Kind.CONDITION -> "What must be true at that moment?"; Kind.ACTION -> "What should Relay do?" },
            style = T.small, color = C.Muted, modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 14.dp),
        )
        Field(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp), placeholder = "Search", leading = "search")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CatChip("All", cat == null) { cat = null }
            cats.forEach { c -> CatChip(c.label, cat == c) { cat = if (cat == c) null else c } }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            val groups = defs.groupBy { it.cat }
            if (showIf) {
                item { SectionLabel("Logic", Modifier.padding(top = 4.dp)) }
                item {
                    PickRow("branch", "If / Else", "Do different things depending on a condition.", null, null) { onPick(Picked.IfElse) }
                }
            }
            groups.forEach { (c, list) ->
                if (!(showIf && c == Cat.LOGIC)) item(key = "h-${c.name}") { SectionLabel(c.label, Modifier.padding(top = 4.dp)) }
                items(list, key = { it.type }) { d ->
                    val needs = d.perms.filter { granted[it] == false }
                    PickRow(d.icon, d.title, d.description, if (d.limitation != null) "Limited" else null, if (needs.isNotEmpty()) "Needs permission" else null) {
                        onPick(Picked.Def(d))
                    }
                }
            }
            if (defs.isEmpty() && !showIf) item {
                Text("Nothing matches “$query”.", style = T.body, color = C.Muted, modifier = Modifier.padding(vertical = 24.dp))
            }
        }
    }
}

@Composable
private fun CatChip(text: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(CircleShape).background(if (on) C.Text else C.Surface).border(1.dp, if (on) C.Text else C.Line, CircleShape)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    ) { Text(text, style = T.small, color = if (on) C.Bg else C.Sub, maxLines = 1) }
}

@Composable
private fun PickRow(icon: String, title: String, desc: String, badge: String?, warn: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(icon, size = 40.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = T.bodyStrong, modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (badge != null) { Spacer(Modifier.width(8.dp)); Chip(badge, Tone.Neutral) }
            }
            Text(desc, style = T.small, color = C.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            if (warn != null) Text(warn, style = T.small, color = C.Warn, modifier = Modifier.padding(top = 2.dp))
        }
    }
}
