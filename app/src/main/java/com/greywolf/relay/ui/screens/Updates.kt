package com.greywolf.relay.ui.screens

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.greywolf.relay.BuildConfig
import com.greywolf.relay.ui.components.*
import com.greywolf.relay.ui.theme.*
import com.greywolf.uplink.Uplink
import com.greywolf.uplink.UplinkBanner
import com.greywolf.uplink.UplinkPanel
import com.greywolf.uplink.UplinkState
import com.greywolf.uplink.UplinkText

// Uplink (in-app updates), same integration as Ebb: the library draws classic Views; Relay hosts them in Compose.

@Composable
fun rememberUplinkState(): UplinkState? {
    if (!Uplink.isInitialized) return null
    var s by remember { mutableStateOf(Uplink.state) }
    DisposableEffect(Unit) {
        val l: (UplinkState) -> Unit = { s = it }
        Uplink.addListener(l)
        onDispose { Uplink.removeListener(l) }
    }
    return s
}

fun uplinkSummary(s: UplinkState?): String {
    val r = s?.releaseOrNull
    return when {
        s == null -> "New versions of Relay, no reinstalling"
        s is UplinkState.Ready -> "${UplinkText.RECEIVED} · ${r?.versionName} ready to install"
        s.hasUpdate && r != null -> UplinkText.newUpdate(r.versionName)
        s is UplinkState.UpToDate -> "Up to date · ${BuildConfig.VERSION_NAME}"
        else -> "Relay ${BuildConfig.VERSION_NAME} · Check uplink for new versions"
    }
}

/** Settings > Updates (Uplink). */
@Composable
fun UpdatesScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(C.Bg)) {
        TopBar("Updates", onBack)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 28.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(UplinkText.SUBTITLE, style = T.small, color = C.Muted, modifier = Modifier.padding(horizontal = 2.dp))
            if (Uplink.isInitialized) {
                AndroidView(
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            clipChildren = false; clipToPadding = false
                            addView(UplinkPanel(ctx), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            RCard(Modifier.fillMaxWidth()) {
                Text("Your rules stay put", style = T.bodyStrong)
                Text("Updates install over the top. Rules, variables and the activity log stay exactly as they are. Every download is checked against Relay's own release key before it can install.",
                    style = T.small, color = C.Muted, modifier = Modifier.padding(top = 3.dp))
            }
        }
    }
}

/** The "Incoming transmission" card at the top of Rules. Takes no space unless an update is waiting, downloading or landed. */
@Composable
fun UplinkCard(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    if (!Uplink.isInitialized) return
    val open by rememberUpdatedState(onOpen)
    var shown by remember { mutableStateOf(false) }
    AndroidView(
        factory = { ctx ->
            UplinkBanner(ctx) { open() }.also { b ->
                shown = b.visibility == android.view.View.VISIBLE
                b.onVisibilityChanged = { shown = it }
            }
        },
        modifier = if (shown) modifier.fillMaxWidth().padding(bottom = 12.dp) else Modifier.fillMaxWidth().height(0.dp),
    )
}
