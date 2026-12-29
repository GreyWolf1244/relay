package com.greywolf.relay.link

import android.content.Context
import android.util.Log
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/**
 * Google's Wearable Data Layer: the normal way a phone app and its watch app talk. It works over Bluetooth when the
 * watch is near and over Wi-Fi / the cloud when it isn't, and only between apps with the same package and signing
 * key. It only reaches the phone the watch is paired with (Galaxy Wearable).
 */
object DataLayer {
    private const val TAG = "RelayDL"

    data class Node(val id: String, val name: String, val nearby: Boolean) {
        val via get() = if (nearby) Via.BLUETOOTH else Via.CLOUD
    }

    /** Devices running the other Relay app right now (reachable). Nearby ones first. */
    suspend fun withCapability(ctx: Context, cap: String, timeoutMs: Long = 6_000): List<Node> = try {
        withTimeout(timeoutMs) {
            Wearable.getCapabilityClient(ctx).getCapability(cap, CapabilityClient.FILTER_REACHABLE).await()
                .nodes.map { Node(it.id, it.displayName, it.isNearby) }.sortedByDescending { it.nearby }
        }
    } catch (e: Exception) {
        Log.d(TAG, "capability: ${e.message}")
        emptyList()
    }

    /** Every connected Wear OS device (with or without Relay installed). */
    suspend fun connected(ctx: Context, timeoutMs: Long = 6_000): List<Node> = try {
        withTimeout(timeoutMs) { Wearable.getNodeClient(ctx).connectedNodes.await().map { Node(it.id, it.displayName, it.isNearby) } }
    } catch (e: Exception) {
        Log.d(TAG, "nodes: ${e.message}")
        emptyList()
    }

    /** Sends a message; returns normally once the other device has received it. */
    suspend fun send(ctx: Context, nodeId: String, path: String, data: ByteArray, timeoutMs: Long = 10_000) {
        withTimeout(timeoutMs) { Wearable.getMessageClient(ctx).sendMessage(nodeId, path, data).await() }
    }

    suspend fun localName(ctx: Context): String = try {
        withTimeout(3_000) { Wearable.getNodeClient(ctx).localNode.await().displayName }
    } catch (e: Exception) { "" }
}

/** Where each app keeps its Wi-Fi pairing (app-private SharedPreferences). */
class PairStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("relay_link", Context.MODE_PRIVATE)

    fun get(): PairRecord? {
        val id = sp.getString("pair_id", null) ?: return null
        val key = sp.getString("key", null)?.let { runCatching { it.unb64() }.getOrNull() } ?: return null
        return PairRecord(id, key, sp.getString("peer", "") ?: "", sp.getLong("at", 0))
    }

    fun save(r: PairRecord) {
        sp.edit().putString("pair_id", r.pairId).putString("key", r.keyB64()).putString("peer", r.peerName).putLong("at", r.pairedAt)
            .remove("host").remove("port").commit()
    }

    fun clear() { sp.edit().clear().commit() }

    /** Last address the peer answered on (tried before searching the network again). */
    var lastAddress: Pair<String, Int>?
        get() = sp.getString("host", null)?.let { h -> sp.getInt("port", 0).takeIf { it > 0 }?.let { h to it } }
        set(v) { sp.edit().apply { if (v == null) remove("host").remove("port") else putString("host", v.first).putInt("port", v.second) }.apply() }

    var lastSeen: Long
        get() = sp.getLong("seen", 0)
        set(v) { sp.edit().putLong("seen", v).apply() }
}
