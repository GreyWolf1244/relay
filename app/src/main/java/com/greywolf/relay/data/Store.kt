package com.greywolf.relay.data

import android.content.Context
import com.greywolf.relay.core.LogEntry
import com.greywolf.relay.core.RelayJson
import com.greywolf.relay.core.Rule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

data class Settings(
    val engineOn: Boolean = true,
    val onboarded: Boolean = false,
    val quietNotification: Boolean = true,
)

/** Lock screen state, persisted so a lock survives the app being killed or the phone restarting. */
data class LockState(
    val active: Boolean = false, val pinHash: String = "", val message: String = "", val until: Long = 0, val ruleName: String = "",
    /** The lock block's look/keypad/behavior/unlock params (core/LockStyle), with {variables} already filled in. */
    val style: Map<String, String> = emptyMap(),
    val ruleId: String = "",
)

/**
 * Everything Relay keeps, in its private files: rules.json, log.json, vars.json and a small prefs file.
 * One process-wide instance; screens and the engine observe the same StateFlows.
 */
class Store private constructor(private val ctx: Context) {
    private val dir = ctx.filesDir
    private val prefs = ctx.getSharedPreferences("relay", Context.MODE_PRIVATE)

    private val _rules = MutableStateFlow(read("rules.json") { RelayJson.rules(it) } ?: emptyList())
    val rules: StateFlow<List<Rule>> = _rules.asStateFlow()

    private val _log = MutableStateFlow(read("log.json") { RelayJson.log(it) } ?: emptyList())
    val log: StateFlow<List<LogEntry>> = _log.asStateFlow()

    private val _vars = MutableStateFlow(read("vars.json") { RelayJson.vars(it) } ?: emptyMap())
    val vars: StateFlow<Map<String, String>> = _vars.asStateFlow()

    private val _settings = MutableStateFlow(Settings(
        engineOn = prefs.getBoolean("engine_on", true),
        onboarded = prefs.getBoolean("onboarded", false),
        quietNotification = prefs.getBoolean("quiet", true),
    ))
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    private fun <T> read(name: String, parse: (String) -> T): T? = runCatching {
        val f = File(dir, name); if (f.exists()) parse(f.readText()) else null
    }.getOrNull()

    private fun write(name: String, text: String) = synchronized(this) {
        val tmp = File(dir, "$name.tmp"); tmp.writeText(text); tmp.renameTo(File(dir, name))
    }

    // ---- rules ----
    fun rule(id: String) = _rules.value.firstOrNull { it.id == id }

    fun upsert(r: Rule) = updateRules { list -> if (list.any { it.id == r.id }) list.map { if (it.id == r.id) r else it } else list + r }

    fun delete(id: String) = updateRules { list -> list.filterNot { it.id == id } }

    fun setEnabled(id: String, on: Boolean) = updateRules { list -> list.map { if (it.id == id) it.copy(enabled = on) else it } }

    fun markRun(id: String, at: Long) = updateRules { list -> list.map { if (it.id == id) it.copy(lastRunAt = at) else it } }

    @Synchronized private fun updateRules(f: (List<Rule>) -> List<Rule>) {
        val next = f(_rules.value)
        _rules.value = next
        write("rules.json", RelayJson.rules(next))
    }

    // ---- log (newest first, capped) ----
    @Synchronized fun addLog(e: LogEntry) {
        val next = (listOf(e) + _log.value).take(300)
        _log.value = next
        write("log.json", RelayJson.log(next))
    }

    @Synchronized fun clearLog() { _log.value = emptyList(); write("log.json", "[]") }

    // ---- variables ----
    @Synchronized fun setVars(m: Map<String, String>) { _vars.value = m; write("vars.json", RelayJson.vars(m)) }

    // ---- settings ----
    fun setEngineOn(on: Boolean) { prefs.edit().putBoolean("engine_on", on).apply(); _settings.value = _settings.value.copy(engineOn = on) }
    fun setOnboarded() { prefs.edit().putBoolean("onboarded", true).apply(); _settings.value = _settings.value.copy(onboarded = true) }

    // ---- lock ----
    fun lockState() = LockState(
        prefs.getBoolean("lock_active", false), prefs.getString("lock_hash", "") ?: "",
        prefs.getString("lock_msg", "") ?: "", prefs.getLong("lock_until", 0), prefs.getString("lock_rule", "") ?: "",
        runCatching { org.json.JSONObject(prefs.getString("lock_style", "{}") ?: "{}").let { o -> o.keys().asSequence().associateWith { o.optString(it) } } }
            .getOrDefault(emptyMap()),
        prefs.getString("lock_rule_id", "") ?: "",
    )

    fun setLock(s: LockState) {
        // commit(): must be on disk before anything can kill the process
        prefs.edit().putBoolean("lock_active", s.active).putString("lock_hash", s.pinHash).putString("lock_msg", s.message)
            .putLong("lock_until", s.until).putString("lock_rule", s.ruleName)
            .putString("lock_style", org.json.JSONObject(s.style as Map<*, *>).toString()).putString("lock_rule_id", s.ruleId).commit()
    }

    companion object {
        @Volatile private var inst: Store? = null
        fun get(ctx: Context): Store = inst ?: synchronized(this) { inst ?: Store(ctx.applicationContext).also { inst = it } }
    }
}
