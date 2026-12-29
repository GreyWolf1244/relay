package com.greywolf.relay.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.greywolf.relay.core.Perm
import com.greywolf.relay.engine.Perms
import com.greywolf.relay.ui.components.*
import com.greywolf.relay.ui.theme.*

/** Number of wizard pages: the permission steps plus "Keep Relay running". */
val WizardPages = Perms.steps.size + 1

/**
 * The permissions center as a step-by-step wizard: progress bar, 2–4 items per step, a one-line why for each,
 * and which ones your rules actually use. The last page is the OnePlus / battery guide.
 */
@Composable
fun PermissionWizard(
    page: Int,
    granted: Map<Perm, Boolean>,
    neededBy: Map<Perm, Int>,
    onGrant: (Perm) -> Unit,
    onPage: (Int) -> Unit,
    onDone: () -> Unit,
    onClose: () -> Unit,
) {
    Column(Modifier.fillMaxSize().background(C.Bg)) {
        TopBar("Permissions", onClose) {
            Text("${page + 1} of $WizardPages", style = T.small, color = C.Muted, modifier = Modifier.padding(end = 14.dp))
        }
        Progress((page + 1f) / WizardPages, Modifier.padding(horizontal = 20.dp))
        AnimatedContent(page, Modifier.weight(1f), label = "wiz", transitionSpec = {
            val dir = if (targetState > initialState) 1 else -1
            (slideInHorizontally { it / 6 * dir } + fadeIn()) togetherWith (slideOutHorizontally { -it / 6 * dir } + fadeOut())
        }) { p ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 26.dp, bottom = 20.dp)) {
                if (p < Perms.steps.size) {
                    val (title, perms) = Perms.steps[p]
                    Text(title, style = T.display)
                    Text(stepBlurb(p), style = T.body, color = C.Sub, modifier = Modifier.padding(top = 8.dp, bottom = 22.dp))
                    RCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
                        perms.forEachIndexed { i, perm ->
                            if (i > 0) Divider(Modifier.padding(start = 66.dp))
                            PermRow(perm, granted[perm] == true, neededBy[perm] ?: 0, locked = perm == Perm.BACKGROUND_LOCATION && granted[Perm.LOCATION] != true) { onGrant(perm) }
                        }
                    }
                    Text("Skip anything you won't use. Rules that need it show a yellow chip until it's allowed.", style = T.small, color = C.Muted,
                        modifier = Modifier.padding(top = 14.dp, start = 4.dp, end = 4.dp))
                } else {
                    BatteryGuide(granted[Perm.BATTERY] == true) { onGrant(Perm.BATTERY) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().navigationBarsPadding().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (page > 0) Btn("Back", { onPage(page - 1) }, kind = BtnKind.Tonal)
            Btn(if (page == WizardPages - 1) "Done" else "Next", { if (page == WizardPages - 1) onDone() else onPage(page + 1) }, Modifier.weight(1f))
        }
    }
}

private fun stepBlurb(p: Int) = when (p) {
    0 -> "So Relay can notify you and stay awake to catch your triggers."
    1 -> "For rules about Bluetooth devices and Wi-Fi networks."
    2 -> "For actions that change settings or cover the screen."
    else -> "For rules that react to apps and their notifications."
}

@Composable
private fun PermRow(perm: Perm, ok: Boolean, used: Int, locked: Boolean, onGrant: () -> Unit) {
    val info = Perms.info.getValue(perm)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
        IconTile(info.icon, size = 36.dp, tint = if (ok) C.Accent else C.Sub, bg = if (ok) C.AccentSoft else C.Raised)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(info.title, style = T.bodyStrong)
            Text(info.why, style = T.small, color = C.Muted, modifier = Modifier.padding(top = 2.dp))
            if (used > 0 && !ok) Text("Used by $used rule${if (used == 1) "" else "s"}", style = T.small, color = C.Warn, modifier = Modifier.padding(top = 3.dp))
        }
        Spacer(Modifier.width(10.dp))
        if (ok) Box(Modifier.size(32.dp).clip(CircleShape).background(C.AccentSoft), contentAlignment = Alignment.Center) {
            Icon(Ico.get("check"), "Allowed", tint = C.Accent, modifier = Modifier.size(17.dp))
        } else Btn("Allow", onGrant, kind = BtnKind.Tonal, height = 36.dp, enabled = !locked)
    }
}

@Composable
fun BatteryGuide(exempt: Boolean, onExempt: () -> Unit) {
    Text("Keep Relay running", style = T.display)
    Text("OnePlus phones close background apps hard. These keep Relay's engine alive so rules fire on time.", style = T.body, color = C.Sub,
        modifier = Modifier.padding(top = 8.dp, bottom = 22.dp))
    RCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
        PermRow(Perm.BATTERY, exempt, 0, false, onExempt)
    }
    Spacer(Modifier.height(16.dp))
    RCard(Modifier.fillMaxWidth()) {
        Text("On the OnePlus 6T", style = T.bodyStrong)
        Spacer(Modifier.height(10.dp))
        listOf(
            "Settings › Battery › Battery optimization › Relay › Don't optimize.",
            "Open Recents, tap the ⋮ (or hold) on Relay's card and choose Lock, so clearing apps skips it.",
            "Settings › Battery › Battery optimization › ⋮ › Advanced optimization: turn off Deep optimization and Sleep standby optimization.",
            "Leave Relay's “Relay is running” notification on. You can hide it from the shade by long-pressing it.",
        ).forEachIndexed { i, s ->
            Row(Modifier.padding(vertical = 5.dp)) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(C.Raised), contentAlignment = Alignment.Center) {
                    Text("${i + 1}", style = T.small, color = C.Sub)
                }
                Spacer(Modifier.width(12.dp))
                Text(s, style = T.small, color = C.Sub, modifier = Modifier.weight(1f))
            }
        }
    }
    Text("Menu names differ a little between OxygenOS versions.", style = T.small, color = C.Muted, modifier = Modifier.padding(top = 12.dp, start = 4.dp))
}
