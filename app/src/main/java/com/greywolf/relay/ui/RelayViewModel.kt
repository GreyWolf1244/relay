package com.greywolf.relay.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.greywolf.relay.core.*
import com.greywolf.relay.data.Store
import com.greywolf.relay.engine.Device
import com.greywolf.relay.engine.Live
import com.greywolf.relay.engine.Perms
import com.greywolf.relay.engine.RelayEngine
import com.greywolf.relay.engine.RelayService
import com.greywolf.relay.engine.Delivery
import com.greywolf.relay.engine.WatchLink
import com.greywolf.relay.link.LanPeer
import com.greywolf.relay.link.PairRecord
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import com.greywolf.relay.ui.screens.PickLists
import com.greywolf.relay.ui.screens.Picked
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Apply [f] to every condition group in a rule (the rule's own and each If/Else's, nested). */
fun Rule.mapGroups(f: (Cond.Group) -> Cond.Group): Rule = copy(condition = f(condition), actions = actions.mapIfs(f))

private fun List<Step>.mapIfs(f: (Cond.Group) -> Cond.Group): List<Step> = map { s ->
    if (s is Step.If) s.copy(cond = f(s.cond), then = s.then.mapIfs(f), otherwise = s.otherwise.mapIfs(f)) else s
}

/** Find a block anywhere in the rule by uid. */
fun Rule.findBlock(uid: String): Block? = allBlocks().firstOrNull { it.uid == uid }

/** Replace a block anywhere in the rule (same uid). */
fun Rule.replaceBlock(b: Block): Rule {
    val t = triggers.map { if (it.uid == b.uid) b else it }
    val withT = copy(triggers = t, actions = actions.mapStep(b.uid) { s -> if (s is Step.Do) Step.Do(b) else s })
    return withT.mapGroups { g -> g.mapNode(b.uid) { n -> if (n is Cond.Leaf) n.copy(block = b) else n } }
}

fun Rule.removeAnywhere(uid: String): Rule =
    copy(triggers = triggers.filterNot { it.uid == uid }, actions = actions.removeStep(uid)).mapGroups { it.removeNode(uid) }

/** Rule screens and the engine share one Store; edits autosave. */
class RelayViewModel(app: Application) : AndroidViewModel(app) {
    val store = Store.get(app)
    val rules = store.rules
    val log = store.log
    val vars = store.vars
    val settings = store.settings

    private val _granted = MutableStateFlow(Perms.all(app))
    val granted: StateFlow<Map<Perm, Boolean>> = _granted.asStateFlow()

    fun refreshPerms() { _granted.value = Perms.all(getApplication()) }

    private fun now() = System.currentTimeMillis()

    // ---- rules ----
    fun newBlank(): String = Rule(name = "", createdAt = now()).also { store.upsert(it) }.id

    fun fromTemplate(t: Template): String = t.build().copy(createdAt = now()).also { store.upsert(it); reschedule() }.id

    fun setEnabled(id: String, on: Boolean) { store.setEnabled(id, on); reschedule() }

    fun duplicate(id: String): String? = store.rule(id)?.duplicated(now())?.also { store.upsert(it); reschedule() }?.id

    fun delete(id: String) { store.delete(id); reschedule() }

    fun edit(id: String, f: (Rule) -> Rule) {
        val r = store.rule(id) ?: return
        store.upsert(f(r))
        if (r.triggers.any { it.type == "time" } || f(r).triggers.any { it.type == "time" }) reschedule()
    }

    private fun reschedule() = runCatching { RelayEngine.scheduleTimes(getApplication()) }

    // ---- building blocks ----

    /** Adds the picked block; returns the uid to open its settings (null when it has none to set). */
    fun addTrigger(id: String, d: BlockDef): String? {
        val b = d.create()
        edit(id) { it.copy(triggers = it.triggers + b) }
        return b.uid.takeIf { d.params.isNotEmpty() }
    }

    fun addCondition(id: String, groupUid: String, d: BlockDef): String? {
        val b = d.create()
        edit(id) { r -> r.mapGroups { g -> if (g.findNode(groupUid) != null) g.addChild(groupUid, Cond.Leaf(b)) else g } }
        return b.uid.takeIf { d.params.isNotEmpty() }
    }

    fun addGroup(id: String, groupUid: String) =
        edit(id) { r -> r.mapGroups { g -> if (g.findNode(groupUid) != null) g.addChild(groupUid, Cond.Group(all = false)) else g } }

    fun addAction(id: String, slot: StepSlot, p: Picked): String? {
        val step: Step = when (p) {
            is Picked.IfElse -> Step.If()
            is Picked.Def -> Step.Do(p.def.create())
        }
        edit(id) { it.copy(actions = it.actions.insertStep(slot, step)) }
        return if (p is Picked.Def && p.def.params.isNotEmpty()) step.uid else null
    }

    fun saveBlock(id: String, b: Block) = edit(id) { it.replaceBlock(b) }
    fun remove(id: String, uid: String) = edit(id) { it.removeAnywhere(uid) }
    fun toggleNot(id: String, uid: String) = edit(id) { r -> r.mapGroups { g -> g.mapNode(uid) { it.withNegate(!it.negate) } } }
    fun groupMode(id: String, uid: String, all: Boolean) = edit(id) { r -> r.mapGroups { g -> g.mapNode(uid) { n -> (n as? Cond.Group)?.copy(all = all) ?: n } } }
    fun move(id: String, uid: String, delta: Int) = edit(id) { it.copy(actions = it.actions.moveStep(uid, delta)) }

    fun testRun(id: String, skipConditions: Boolean) { store.rule(id)?.let { RelayEngine.testRun(getApplication(), it, skipConditions) } }

    // ---- settings ----
    fun setEngine(on: Boolean) {
        store.setEngineOn(on)
        if (on) RelayService.start(getApplication()) else RelayService.stop(getApplication())
        reschedule()
    }

    fun clearLog() = store.clearLog()
    fun clearVars() = store.setVars(emptyMap())
    fun onboarded() = store.setOnboarded()

    fun pickLists(): PickLists {
        val ctx = getApplication<Application>()
        return PickLists(
            btDevices = Device.pairedDevices(ctx),
            btAllowed = Perms.granted(ctx, Perm.BLUETOOTH),
            apps = Device.apps(ctx),
            currentSsid = Live.ssid ?: Device.currentSsid(ctx),
            vars = (vars.value.keys + rules.value.flatMap { r -> r.allBlocks().filter { it.type == "set_var" }.map { it.p("name") } })
                .filter { it.isNotBlank() }.distinct().sorted(),
            rules = rules.value.map { it.id to it.name.ifBlank { "Untitled rule" } },
        )
    }

    // ---- watch ----
    val watch = WatchLink.state

    fun refreshWatch() { viewModelScope.launch { WatchLink.refresh(getApplication()) } }

    fun sendWatchTest(done: (Delivery) -> Unit) { viewModelScope.launch { done(WatchLink.sendTest(getApplication())) } }

    fun findPairingWatches(done: (List<LanPeer>) -> Unit) { viewModelScope.launch { done(WatchLink.findPairingWatches(getApplication())) } }

    fun pairWatch(peer: LanPeer, pin: String, done: (Result<PairRecord>) -> Unit) {
        viewModelScope.launch { done(runCatching { WatchLink.pair(getApplication(), peer, pin) }) }
    }

    fun unpairWatch() = WatchLink.unpair(getApplication())
    fun retryWatchQueue() = WatchLink.flushNow(getApplication())
    fun clearWatchQueue() = WatchLink.clearQueue(getApplication())

    /** Permissions still missing that enabled rules need, plus the two every setup wants. */
    fun setupLeft(g: Map<Perm, Boolean>, rs: List<Rule>): Int {
        val need = rs.filter { it.enabled }.flatMap { Perms.needed(it) }.toSet() + setOf(Perm.NOTIFICATIONS, Perm.BATTERY)
        return need.count { g[it] != true }
    }
}
