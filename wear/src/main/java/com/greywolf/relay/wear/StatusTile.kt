package com.greywolf.relay.wear

import android.content.Context
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DeviceParametersBuilders
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.protolayout.material.ChipColors
import androidx.wear.protolayout.material.CompactChip
import androidx.wear.protolayout.material.Text
import androidx.wear.protolayout.material.Typography
import androidx.wear.protolayout.material.layouts.PrimaryLayout
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import com.greywolf.relay.link.Via
import kotlinx.coroutines.launch

/** A tile: is the watch connected to Relay on the phone, and how (Bluetooth / Wi-Fi / cloud). Tap to open Relay. */
class StatusTile : TileService() {
    override fun onTileRequest(req: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        CallbackToFutureAdapter.getFuture { c ->
            WatchHub.init(this)
            val s = WatchHub.status.value
            val last = WatchHub.notes.value.firstOrNull()
            c.set(TileBuilders.Tile.Builder().setResourcesVersion("1").setFreshnessIntervalMillis(15 * 60_000L)
                .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(layout(this, req.deviceConfiguration, s, last?.title))).build())
            "tile"
        }

    override fun onTileResourcesRequest(req: RequestBuilders.ResourcesRequest): ListenableFuture<ResourceBuilders.Resources> =
        CallbackToFutureAdapter.getFuture { c -> c.set(ResourceBuilders.Resources.Builder().setVersion("1").build()); "res" }

    override fun onTileEnterEvent(requestParams: androidx.wear.tiles.EventBuilders.TileEnterEvent) {
        PhoneLink.scope.launch { WatchHub.refresh(this@StatusTile) }
    }

    companion object {
        private const val ACCENT = 0xFF8AB0FF.toInt()
        private const val GOOD = 0xFF8FE3B6.toInt()
        private const val MUTED = 0xFF8A91A0.toInt()
        private const val TEXT = 0xFFECEEF3.toInt()

        fun requestUpdate(ctx: Context) { runCatching { getUpdater(ctx).requestUpdate(StatusTile::class.java) } }

        fun layout(ctx: Context, dp: DeviceParametersBuilders.DeviceParameters, s: LinkStatus, last: String?): LayoutElementBuilders.LayoutElement {
            val open = ModifiersBuilders.Clickable.Builder().setId("open").setOnClick(
                ActionBuilders.LaunchAction.Builder().setAndroidActivity(
                    ActionBuilders.AndroidActivity.Builder().setPackageName(ctx.packageName).setClassName(MainActivity::class.java.name).build()
                ).build()
            ).build()
            val headline = when (s.via) {
                Via.BLUETOOTH -> "Bluetooth"
                Via.CLOUD -> "Cloud"
                Via.WIFI -> "Wi-Fi"
                Via.NONE -> "Offline"
            }
            val sub = when {
                s.connected && s.phone.isNotBlank() -> s.phone
                s.connected -> "Connected"
                s.wifiPairedWith.isNotBlank() && !s.wifiLinkOn -> "Wi-Fi link off"
                else -> "Open Relay on your phone"
            }
            return PrimaryLayout.Builder(dp)
                .setPrimaryLabelTextContent(Text.Builder(ctx, "Relay").setTypography(Typography.TYPOGRAPHY_CAPTION1).setColor(argb(ACCENT)).build())
                .setContent(
                    LayoutElementBuilders.Column.Builder()
                        .addContent(Text.Builder(ctx, headline).setTypography(Typography.TYPOGRAPHY_DISPLAY3)
                            .setColor(argb(if (s.connected) GOOD else MUTED)).build())
                        .addContent(Text.Builder(ctx, sub).setTypography(Typography.TYPOGRAPHY_CAPTION2).setColor(argb(MUTED)).setMaxLines(1).build())
                        .apply {
                            if (!last.isNullOrBlank()) addContent(Text.Builder(ctx, last).setTypography(Typography.TYPOGRAPHY_CAPTION2)
                                .setColor(argb(TEXT)).setMaxLines(1).build())
                        }
                        .build()
                )
                .setPrimaryChipContent(
                    CompactChip.Builder(ctx, "Open", open, dp).setChipColors(ChipColors(ACCENT, 0xFF0B1631.toInt())).build()
                )
                .build()
        }
    }
}
