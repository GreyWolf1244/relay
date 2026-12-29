package com.greywolf.relay.wear

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import com.greywolf.relay.link.NoteButton
import com.greywolf.relay.link.Via
import com.greywolf.relay.link.Vibe
import com.greywolf.relay.link.WatchNote
import com.greywolf.relay.wear.ui.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The watch app on a round Galaxy Watch-sized screen (clipped to the circle), rendered to wear/build/screenshots. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@Config(sdk = [33], qualifiers = "w227dp-h227dp-small-notlong-round-watch-xhdpi-keyshidden-nonav")
class WearScreenshotTest {
    @get:Rule val rule = createComposeRule()
    private val now = 1_767_000_000_000L
    private val M = 60_000L

    private fun shot(name: String, content: @Composable () -> Unit) {
        rule.setContent {
            RelayWearTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF2A2D33))) {
                    Box(Modifier.fillMaxSize().clip(CircleShape).background(W.Bg)) { content() }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1500)
        rule.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    private val notes = listOf(
        WatchNote("1", "Phone at 15%", "Plug it in when you can.", Vibe.DOUBLE, "battery", "amber",
            listOf(NoteButton(NoteButton.DISMISS, "Dismiss")), now - 3 * M, "Battery on your wrist"),
        WatchNote("2", "Car mode", "Drive safe. Music's on.", Vibe.SHORT, "car", "blue",
            listOf(NoteButton(NoteButton.RUN, "Lights off", "r1")), now - 52 * M, "Car mode"),
        WatchNote("3", "Bedtime in 10 min", "", Vibe.LONG, "moon", "violet", emptyList(), now - 5 * 3600_000L, "Bedtime"),
    )

    private val linked = LinkStatus(Via.BLUETOOTH, "OnePlus 6T", wifiPairedWith = "OnePlus 6T", wifiLinkOn = false)

    @Test fun pairing() = shot("w01_pairing_pin") {
        PairScreen(PairUi.ShowPin("482913", now + 134_000, "192.168.1.40:40123"), now)
    }

    @Test fun notifications() = shot("w02_notifications") {
        HomeScreen(HomeUi(linked, notes, now, "1.0.0", "Up to date"))
    }

    @Test fun note() = shot("w03_note") {
        NoteScreen(notes[1], now)
    }

    @Test fun paired() = shot("w04_paired") { PairScreen(PairUi.Paired("OnePlus 6T"), now) }

    @Test fun emptyWifi() = shot("w05_empty_wifi") {
        HomeScreen(HomeUi(LinkStatus(Via.WIFI, "OnePlus 6T", wifiPairedWith = "OnePlus 6T", wifiLinkOn = true, wifiUp = true), emptyList(), now, "1.0.0", "Check for a new version"))
    }

    @Test fun waitingForWifi() = shot("w06_waiting_wifi") { PairScreen(PairUi.WaitingForWifi, now) }

    @Test fun updates() = shot("w07_updates") {
        UpdatesScreen("1.1.0", "Relay 1.1.1 is ready to download", "Download · 1.4 MB", {}, InstallPerm.HIDDEN)
    }

    @Test fun approve() = shot("w08_approve_prompt") {
        ApprovePrompt(ApproveUi("Bedtime lock", "OnePlus 6T", now + 48_000), now)
    }

    @Test fun approveSwiping() = shot("w09_approve_swiping") {
        ApprovePrompt(ApproveUi("Bedtime lock", "OnePlus 6T", now + 31_000, needsPin = true), now, startFraction = 0.6f)
    }

    @Test fun approved() = shot("w10_approved") {
        ApprovePrompt(ApproveUi("Bedtime lock", "OnePlus 6T", now + 30_000, stage = ApproveUi.Stage.APPROVED), now)
    }
}
