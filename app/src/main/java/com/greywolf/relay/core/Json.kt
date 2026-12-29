package com.greywolf.relay.core

import org.json.JSONArray
import org.json.JSONObject

/** Rules, the run log and variables as JSON (org.json; schema-free so older files keep loading). */
object RelayJson {
    fun block(b: Block) = JSONObject().put("t", b.type).put("u", b.uid).put("p", JSONObject(b.params))

    fun block(o: JSONObject): Block {
        val p = o.optJSONObject("p") ?: JSONObject()
        val m = p.keys().asSequence().associateWith { p.optString(it) }
        return Block(o.getString("t"), m, o.optString("u").ifBlank { newId() })
    }

    fun cond(c: Cond): JSONObject = when (c) {
        is Cond.Leaf -> JSONObject().put("k", "leaf").put("n", c.negate).put("b", block(c.block))
        is Cond.Group -> JSONObject().put("k", "group").put("n", c.negate).put("all", c.all).put("u", c.uid)
            .put("c", JSONArray().apply { c.children.forEach { put(cond(it)) } })
    }

    fun cond(o: JSONObject): Cond = if (o.optString("k") == "leaf") Cond.Leaf(block(o.getJSONObject("b")), o.optBoolean("n"))
    else group(o)

    fun group(o: JSONObject?): Cond.Group {
        if (o == null) return Cond.Group()
        val arr = o.optJSONArray("c") ?: JSONArray()
        return Cond.Group(o.optBoolean("all", true), (0 until arr.length()).map { cond(arr.getJSONObject(it)) }, o.optBoolean("n"),
            o.optString("u").ifBlank { newId() })
    }

    fun step(s: Step): JSONObject = when (s) {
        is Step.Do -> JSONObject().put("k", "do").put("b", block(s.block))
        is Step.If -> JSONObject().put("k", "if").put("u", s.uid).put("c", cond(s.cond))
            .put("then", steps(s.then)).put("else", steps(s.otherwise))
    }

    fun steps(l: List<Step>) = JSONArray().apply { l.forEach { put(step(it)) } }

    fun steps(a: JSONArray?): List<Step> = if (a == null) emptyList() else (0 until a.length()).map { step(a.getJSONObject(it)) }

    fun step(o: JSONObject): Step = if (o.optString("k") == "if")
        Step.If(group(o.optJSONObject("c")), steps(o.optJSONArray("then")), steps(o.optJSONArray("else")), o.optString("u").ifBlank { newId() })
    else Step.Do(block(o.getJSONObject("b")))

    fun rule(r: Rule): JSONObject = JSONObject()
        .put("id", r.id).put("name", r.name).put("enabled", r.enabled).put("icon", r.icon)
        .put("createdAt", r.createdAt).put("lastRunAt", r.lastRunAt)
        .put("triggers", JSONArray().apply { r.triggers.forEach { put(block(it)) } })
        .put("condition", cond(r.condition))
        .put("actions", steps(r.actions))

    fun rule(o: JSONObject): Rule {
        val t = o.optJSONArray("triggers") ?: JSONArray()
        return Rule(
            id = o.optString("id").ifBlank { newId() },
            name = o.optString("name", "Rule"),
            enabled = o.optBoolean("enabled", true),
            triggers = (0 until t.length()).map { block(t.getJSONObject(it)) },
            condition = group(o.optJSONObject("condition")),
            actions = steps(o.optJSONArray("actions")),
            icon = o.optString("icon", "bolt"),
            createdAt = o.optLong("createdAt"),
            lastRunAt = o.optLong("lastRunAt"),
        )
    }

    fun rules(l: List<Rule>): String = JSONObject().put("schema", 1).put("rules", JSONArray().apply { l.forEach { put(rule(it)) } }).toString()

    fun rules(text: String): List<Rule> {
        if (text.isBlank()) return emptyList()
        val a = JSONObject(text).optJSONArray("rules") ?: return emptyList()
        return (0 until a.length()).mapNotNull { runCatching { rule(a.getJSONObject(it)) }.getOrNull() }
    }

    fun log(l: List<LogEntry>): String = JSONArray().apply {
        l.forEach { e ->
            put(JSONObject().put("r", e.ruleId).put("n", e.ruleName).put("at", e.at).put("o", e.outcome.name).put("c", e.cause)
                .put("l", JSONArray(e.lines)))
        }
    }.toString()

    fun log(text: String): List<LogEntry> {
        if (text.isBlank()) return emptyList()
        val a = JSONArray(text)
        return (0 until a.length()).mapNotNull { i ->
            runCatching {
                val o = a.getJSONObject(i)
                val l = o.optJSONArray("l") ?: JSONArray()
                LogEntry(o.getString("r"), o.optString("n"), o.optLong("at"), Outcome.valueOf(o.optString("o", "RAN")), o.optString("c"),
                    (0 until l.length()).map { l.getString(it) })
            }.getOrNull()
        }
    }

    fun vars(m: Map<String, String>) = JSONObject(m).toString()
    fun vars(text: String): Map<String, String> = if (text.isBlank()) emptyMap() else
        JSONObject(text).let { o -> o.keys().asSequence().associateWith { o.optString(it) } }
}
