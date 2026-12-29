package com.greywolf.relay.core

import java.util.UUID

fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

/**
 * One building block: a trigger, a condition or an action. [type] names its [BlockDef] in [Catalog];
 * [params] are its settings as plain strings (so rules serialize trivially and old rules keep loading).
 */
data class Block(val type: String, val params: Map<String, String> = emptyMap(), val uid: String = newId()) {
    fun p(key: String): String = params[key] ?: ""
    fun int(key: String, def: Int = 0): Int = params[key]?.trim()?.toIntOrNull() ?: def
    fun with(key: String, value: String) = copy(params = params + (key to value))
    fun with(vararg kv: Pair<String, String>) = copy(params = params + kv)
    val def: BlockDef? get() = Catalog.byType[type]
}

/** Conditions: leaves and nestable ALL (AND) / ANY (OR) groups; either can be negated (NOT). */
sealed interface Cond {
    val uid: String
    val negate: Boolean

    data class Leaf(val block: Block, override val negate: Boolean = false, override val uid: String = block.uid) : Cond
    data class Group(
        val all: Boolean = true,
        val children: List<Cond> = emptyList(),
        override val negate: Boolean = false,
        override val uid: String = newId(),
    ) : Cond
}

/** Actions run top to bottom. [If] holds a condition group and two branches (each a list of steps, nestable). */
sealed interface Step {
    val uid: String

    data class Do(val block: Block) : Step { override val uid: String get() = block.uid }
    data class If(
        val cond: Cond.Group = Cond.Group(),
        val then: List<Step> = emptyList(),
        val otherwise: List<Step> = emptyList(),
        override val uid: String = newId(),
    ) : Step
}

data class Rule(
    val id: String = newId(),
    val name: String = "New rule",
    val enabled: Boolean = true,
    /** Fires when ANY of these happens. */
    val triggers: List<Block> = emptyList(),
    /** Must hold (evaluated when a trigger fires). An empty group always passes. */
    val condition: Cond.Group = Cond.Group(),
    val actions: List<Step> = emptyList(),
    val icon: String = "bolt",
    val createdAt: Long = 0,
    val lastRunAt: Long = 0,
) {
    /** Every block in the rule (triggers, condition leaves, actions, nested). */
    fun allBlocks(): List<Block> = triggers + condition.leaves().map { it.block } + actions.flatBlocks()
}

// ---------- tree helpers (pure; used by the editor and the engine) ----------

fun Cond.leaves(): List<Cond.Leaf> = when (this) {
    is Cond.Leaf -> listOf(this)
    is Cond.Group -> children.flatMap { it.leaves() }
}

fun List<Step>.flatBlocks(): List<Block> = flatMap {
    when (it) {
        is Step.Do -> listOf(it.block)
        is Step.If -> it.cond.leaves().map { l -> l.block } + it.then.flatBlocks() + it.otherwise.flatBlocks()
    }
}

/** Replace the node with [uid] anywhere under this group (the group itself included). */
fun Cond.Group.mapNode(uid: String, f: (Cond) -> Cond?): Cond.Group {
    if (this.uid == uid) return (f(this) as? Cond.Group) ?: this
    return copy(children = children.mapNotNull { c ->
        when {
            c.uid == uid -> f(c)
            c is Cond.Group -> c.mapNode(uid, f)
            else -> c
        }
    })
}

fun Cond.Group.removeNode(uid: String): Cond.Group = mapNode(uid) { null }

fun Cond.Group.addChild(groupUid: String, child: Cond): Cond.Group =
    mapNode(groupUid) { g -> (g as Cond.Group).copy(children = g.children + child) }

fun Cond.Group.findNode(uid: String): Cond? {
    if (this.uid == uid) return this
    for (c in children) {
        if (c.uid == uid) return c
        if (c is Cond.Group) c.findNode(uid)?.let { return it }
    }
    return null
}

fun Cond.withNegate(n: Boolean): Cond = when (this) {
    is Cond.Leaf -> copy(negate = n)
    is Cond.Group -> copy(negate = n)
}

/** Transform the step with [uid] (null removes it), searching inside If branches too. */
fun List<Step>.mapStep(uid: String, f: (Step) -> Step?): List<Step> = mapNotNull { s ->
    when {
        s.uid == uid -> f(s)
        s is Step.If -> s.copy(then = s.then.mapStep(uid, f), otherwise = s.otherwise.mapStep(uid, f))
        else -> s
    }
}

fun List<Step>.removeStep(uid: String) = mapStep(uid) { null }

fun List<Step>.findStep(uid: String): Step? {
    for (s in this) {
        if (s.uid == uid) return s
        if (s is Step.If) (s.then.findStep(uid) ?: s.otherwise.findStep(uid))?.let { return it }
    }
    return null
}

/** Move a step up (-1) or down (+1) inside the list that holds it. */
fun List<Step>.moveStep(uid: String, delta: Int): List<Step> {
    val i = indexOfFirst { it.uid == uid }
    if (i >= 0) {
        val j = (i + delta).coerceIn(0, size - 1)
        if (i == j) return this
        return toMutableList().apply { add(j, removeAt(i)) }
    }
    return map { s -> if (s is Step.If) s.copy(then = s.then.moveStep(uid, delta), otherwise = s.otherwise.moveStep(uid, delta)) else s }
}

/** Where a new step goes: the top level (parent null) or one branch of an If. */
data class StepSlot(val parentIf: String? = null, val elseBranch: Boolean = false)

fun List<Step>.insertStep(slot: StepSlot, step: Step): List<Step> {
    if (slot.parentIf == null) return this + step
    return mapStep(slot.parentIf) { s ->
        val f = s as Step.If
        if (slot.elseBranch) f.copy(otherwise = f.otherwise + step) else f.copy(then = f.then + step)
    }
}

/** A deep copy with fresh uids (Duplicate rule / duplicate block). */
fun Rule.duplicated(now: Long): Rule = copy(
    id = newId(), name = "$name copy", createdAt = now, lastRunAt = 0,
    triggers = triggers.map { it.copy(uid = newId()) },
    condition = condition.fresh() as Cond.Group,
    actions = actions.map { it.fresh() },
)

fun Cond.fresh(): Cond = when (this) {
    is Cond.Leaf -> Cond.Leaf(block.copy(uid = newId()), negate)
    is Cond.Group -> Cond.Group(all, children.map { it.fresh() }, negate)
}

fun Step.fresh(): Step = when (this) {
    is Step.Do -> Step.Do(block.copy(uid = newId()))
    is Step.If -> Step.If(cond.fresh() as Cond.Group, then.map { it.fresh() }, otherwise.map { it.fresh() })
}

// ---------- days of week: bit 0 = Monday … bit 6 = Sunday ----------
object Days {
    const val ALL = 0b1111111
    const val WEEKDAYS = 0b0011111
    const val WEEKENDS = 0b1100000
    val SHORT = listOf("M", "T", "W", "T", "F", "S", "S")
    val NAMES = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

    /** [isoDay] 1 = Monday … 7 = Sunday. An empty mask means every day. */
    fun has(mask: Int, isoDay: Int) = mask == 0 || (mask shr (isoDay - 1)) and 1 == 1

    fun label(mask: Int): String = when (mask) {
        0, ALL -> "every day"
        WEEKDAYS -> "weekdays"
        WEEKENDS -> "weekends"
        0b0001111 or 0b1000000 -> "Sun–Thu"
        else -> (0..6).filter { (mask shr it) and 1 == 1 }.joinToString(", ") { NAMES[it] }
    }
}

/** "HH:mm" <-> minutes since midnight. */
object Clock {
    fun parse(s: String, def: Int = 0): Int {
        val parts = s.trim().split(":")
        if (parts.size != 2) return def
        val h = parts[0].toIntOrNull() ?: return def
        val m = parts[1].toIntOrNull() ?: return def
        if (h !in 0..23 || m !in 0..59) return def
        return h * 60 + m
    }

    fun fmt(min: Int): String = "%02d:%02d".format((min / 60) % 24, min % 60)

    /** 12-hour label, e.g. 22:30 -> "10:30 PM". */
    fun label(min: Int): String {
        val h = (min / 60) % 24
        val m = min % 60
        val h12 = if (h % 12 == 0) 12 else h % 12
        return "$h12:%02d %s".format(m, if (h < 12) "AM" else "PM")
    }
}
