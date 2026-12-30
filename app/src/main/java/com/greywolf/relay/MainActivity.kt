package com.greywolf.relay

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.greywolf.relay.core.*
import com.greywolf.relay.engine.Delivery
import com.greywolf.relay.engine.Perms
import com.greywolf.relay.engine.RelayService
import com.greywolf.relay.engine.ShortcutActivity
import com.greywolf.relay.ui.RelayViewModel
import com.greywolf.relay.ui.components.BottomNav
import com.greywolf.relay.ui.components.Btn
import com.greywolf.relay.ui.components.BtnKind
import com.greywolf.relay.ui.screens.*
import com.greywolf.relay.ui.theme.*

class MainActivity : ComponentActivity() {
    private val vm: RelayViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(C.Bg.toArgb()), SystemBarStyle.dark(C.Bg.toArgb()))
        RelayService.start(this)
        val deep = intent?.getStringExtra("open")
        setContent { RelayTheme { RelayRoot(vm, deep) } }
    }
}

private sealed interface Screen {
    data class Home(val tab: Int) : Screen
    data class Editor(val id: String) : Screen
    data class Wizard(val page: Int) : Screen
    data object Updates : Screen
    data object Watch : Screen
    data object OneUse : Screen
}

private sealed interface Sheet {
    data object NewRule : Sheet
    data class Pick(val kind: Kind, val ruleId: String, val groupUid: String? = null, val slot: StepSlot? = null) : Sheet
    data class Edit(val ruleId: String, val uid: String) : Sheet
    data object PairWatch : Sheet
}

@Composable
private fun RelayRoot(vm: RelayViewModel, deep: String?) {
    val ctx = LocalContext.current
    val rules by vm.rules.collectAsStateWithLifecycle()
    val log by vm.log.collectAsStateWithLifecycle()
    val vars by vm.vars.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val granted by vm.granted.collectAsStateWithLifecycle()
    val watch by vm.watch.collectAsStateWithLifecycle()
    val oneUse by remember { com.greywolf.relay.data.Store.get(ctx).oneUse }.collectAsStateWithLifecycle()
    var watchTest by remember { mutableStateOf<String?>(null) }
    var watchTesting by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refreshPerms(); now = System.currentTimeMillis() }

    var screen by remember { mutableStateOf<Screen>(if (deep == "updates") Screen.Updates else if (!settings.onboarded) Screen.Wizard(0) else Screen.Home(0)) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    var confirmTest by remember { mutableStateOf<String?>(null) }
    var pendingRuntime by remember { mutableStateOf<Perm?>(null) }

    val runtimeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.refreshPerms()
        val p = pendingRuntime
        // denied twice = Android won't ask again: send them to the app's settings page
        if (p != null && !Perms.granted(ctx, p)) runCatching { ctx.startActivity(Perms.intent(ctx, p)) }
        pendingRuntime = null
    }
    val grant: (Perm) -> Unit = { p ->
        val rt = Perms.runtime(p)
        if (rt.isNotEmpty()) { pendingRuntime = p; runtimeLauncher.launch(rt) }
        else runCatching { ctx.startActivity(Perms.intent(ctx, p)) }.onFailure { Toast.makeText(ctx, "Open Settings to allow this", Toast.LENGTH_LONG).show() }
    }
    val neededBy = remember(rules) { rules.filter { it.enabled }.flatMap { Perms.needed(it) }.groupingBy { it }.eachCount() }

    BackHandler(enabled = screen !is Screen.Home || (screen as? Screen.Home)?.tab != 0) {
        screen = when (val s = screen) {
            is Screen.Home -> Screen.Home(0)
            is Screen.Wizard -> if (s.page > 0) Screen.Wizard(s.page - 1) else { vm.onboarded(); Screen.Home(0) }
            is Screen.Updates, is Screen.Watch, is Screen.OneUse -> Screen.Home(2)
            is Screen.Editor -> Screen.Home(0)
        }
    }

    Box(Modifier.fillMaxSize().background(C.Bg)) {
        val reduce = LocalReduceMotion.current
        AnimatedContent(screen, label = "nav", contentKey = { if (it is Screen.Home) "home" else it.toString() }, transitionSpec = {
            val forward = targetState !is Screen.Home
            if (reduce) fadeIn(snap()) togetherWith fadeOut(snap())
            else (fadeIn(tween(220)) + slideInHorizontally(spring(0.9f, 500f)) { if (forward) it / 10 else -it / 10 }) togetherWith
                (fadeOut(tween(160)) + slideOutHorizontally(spring(0.9f, 500f)) { if (forward) -it / 14 else it / 14 })
        }) { s ->
            when (s) {
                is Screen.Home -> Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) {
                        when (s.tab) {
                            0 -> RulesScreen(
                                rows = rules.map { RuleRow(it, Perms.missing(it, granted)) },
                                engineOn = settings.engineOn, setupLeft = vm.setupLeft(granted, rules), now = now,
                                onToggle = vm::setEnabled, onOpen = { screen = Screen.Editor(it) }, onNew = { sheet = Sheet.NewRule },
                                onSetup = { screen = Screen.Wizard(0) },
                                banner = { UplinkCard({ screen = Screen.Updates }) },
                            )
                            1 -> ActivityScreen(log, now, vm::clearLog)
                            else -> SettingsScreen(
                                SettingsUi(settings.engineOn, granted.count { it.value }, granted.size, granted[Perm.BATTERY] == true,
                                    uplinkSummary(rememberUplinkState()), vars, BuildConfig.VERSION_NAME, watchSummary(watch), watch.watchOutOfDate),
                                onEngine = vm::setEngine, onPerms = { screen = Screen.Wizard(0) }, onBattery = { screen = Screen.Wizard(WizardPages - 1) },
                                onUpdates = { screen = Screen.Updates }, onClearVars = vm::clearVars,
                                onWatch = { screen = Screen.Watch },
                                oneUse = oneUseSummary(oneUse, now), onOneUse = { screen = Screen.OneUse },
                            )
                        }
                    }
                    BottomNav(Tabs, s.tab) { screen = Screen.Home(it) }
                }
                is Screen.Editor -> {
                    val rule = rules.firstOrNull { it.id == s.id }
                    if (rule == null) LaunchedEffect(Unit) { screen = Screen.Home(0) } else EditorScreen(rule, Perms.missing(rule, granted), EditorCallbacks(
                        onBack = { screen = Screen.Home(0) },
                        onRename = { n -> vm.edit(rule.id) { it.copy(name = n.take(60)) } },
                        onEnabled = { vm.setEnabled(rule.id, it) },
                        onTest = { if (rule.condition.children.isEmpty()) { vm.testRun(rule.id, false); toast(ctx, "Test run started · see Activity") } else confirmTest = rule.id },
                        onDuplicate = { vm.duplicate(rule.id)?.let { screen = Screen.Editor(it) } },
                        onShortcut = { pinShortcut(ctx, rule) },
                        onDelete = { confirmDelete = rule.id },
                        onGrant = { screen = Screen.Wizard(Perms.steps.indexOfFirst { st -> st.second.contains(Perms.missing(rule, granted).first()) }.coerceAtLeast(0)) },
                        onAddTrigger = { sheet = Sheet.Pick(Kind.TRIGGER, rule.id) },
                        onAddCondition = { g -> sheet = Sheet.Pick(Kind.CONDITION, rule.id, groupUid = g) },
                        onAddGroup = { g -> vm.addGroup(rule.id, g) },
                        onAddAction = { slot -> sheet = Sheet.Pick(Kind.ACTION, rule.id, slot = slot) },
                        onEdit = { uid -> if (rule.findBlockSafe(uid)) sheet = Sheet.Edit(rule.id, uid) },
                        onRemove = { uid -> vm.remove(rule.id, uid) },
                        onNot = { uid -> vm.toggleNot(rule.id, uid) },
                        onGroupMode = { uid, all -> vm.groupMode(rule.id, uid, all) },
                        onMove = { uid, d -> vm.move(rule.id, uid, d) },
                    ))
                }
                is Screen.Wizard -> PermissionWizard(s.page, granted, neededBy, grant,
                    onPage = { screen = Screen.Wizard(it) },
                    onDone = { vm.onboarded(); RelayService.start(ctx); screen = Screen.Home(0) },
                    onClose = { vm.onboarded(); screen = Screen.Home(0) })
                Screen.Updates -> UpdatesScreen { screen = Screen.Home(2) }
                Screen.OneUse -> {
                    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(30_000) } }
                    OneUseScreen(oneUse, now, onBack = { screen = Screen.Home(2) },
                        onSave = { pin, label, ttl ->
                            com.greywolf.relay.data.Store.get(ctx).addOneUse(com.greywolf.relay.core.OneUse.make(pin, label, com.greywolf.relay.core.OneUsePin.PHONE, System.currentTimeMillis(), ttl))
                        },
                        onRevoke = { com.greywolf.relay.data.Store.get(ctx).removeOneUse(it) })
                }
                Screen.Watch -> {
                    LaunchedEffect(Unit) { vm.refreshWatch() }
                    WatchScreen(watch, now, onBack = { screen = Screen.Home(2) }, onPair = { sheet = Sheet.PairWatch },
                        onTest = {
                            watchTesting = true; watchTest = "… sending"
                            vm.sendWatchTest { d ->
                                watchTesting = false
                                watchTest = when (d) {
                                    is Delivery.Delivered -> "✓ Delivered via ${linkName(d.via)}"
                                    is Delivery.Queued -> "Queued: ${d.reason}"
                                    is Delivery.Failed -> d.reason.replaceFirstChar { it.uppercase() }
                                }
                                vm.refreshWatch()
                            }
                        },
                        onUnpair = vm::unpairWatch, onRetry = vm::retryWatchQueue, onClearQueue = vm::clearWatchQueue,
                        testResult = watchTest, testing = watchTesting)
                }
            }
        }

        // ---------- sheets ----------
        sheet?.let { sh ->
            val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(onDismissRequest = { sheet = null }, sheetState = state, containerColor = C.Surface, scrimColor = C.Bg.copy(alpha = 0.7f),
                dragHandle = { BottomSheetDefaults.DragHandle(color = C.Faint) }) {
                when (sh) {
                    Sheet.NewRule -> NewRuleSheet(
                        onBlank = { val id = vm.newBlank(); sheet = null; screen = Screen.Editor(id) },
                        onTemplate = { t -> val id = vm.fromTemplate(t); sheet = null; screen = Screen.Editor(id) },
                    )
                    is Sheet.Pick -> BlockPicker(sh.kind, granted, { picked ->
                        val uid = when (sh.kind) {
                            Kind.TRIGGER -> vm.addTrigger(sh.ruleId, (picked as Picked.Def).def)
                            Kind.CONDITION -> vm.addCondition(sh.ruleId, sh.groupUid!!, (picked as Picked.Def).def)
                            Kind.ACTION -> vm.addAction(sh.ruleId, sh.slot ?: StepSlot(), picked)
                        }
                        sheet = if (uid != null) Sheet.Edit(sh.ruleId, uid) else null
                    }, Modifier.fillMaxHeight(0.92f))
                    Sheet.PairWatch -> PairSheet(
                        find = { done -> vm.findPairingWatches(done) },
                        pair = { peer, pin, done -> vm.pairWatch(peer, pin) { r -> done(r.map { it.peerName }); if (r.isSuccess) vm.refreshWatch() } },
                        onClose = { sheet = null },
                    )
                    is Sheet.Edit -> {
                        val rule = rules.firstOrNull { it.id == sh.ruleId }
                        val block = rule?.allBlocks()?.firstOrNull { it.uid == sh.uid }
                        if (block == null) LaunchedEffect(Unit) { sheet = null } else {
                            val lists = remember(sh.uid, granted) { vm.pickLists() }
                            BlockEditor(block, lists,
                                onSave = { vm.saveBlock(sh.ruleId, it); sheet = null },
                                onRemove = { vm.remove(sh.ruleId, sh.uid); sheet = null },
                                onGrantBt = { grant(Perm.BLUETOOTH) })
                        }
                    }
                }
            }
        }

        confirmDelete?.let { id ->
            AlertDialog(onDismissRequest = { confirmDelete = null }, containerColor = C.Raised,
                title = { Text("Delete this rule?", style = T.title) },
                text = { Text("It stops running and its blocks are gone. The activity log keeps its past runs.", style = T.body, color = C.Sub) },
                confirmButton = { Btn("Delete", { vm.delete(id); confirmDelete = null; screen = Screen.Home(0) }, kind = BtnKind.Danger, height = 40.dp) },
                dismissButton = { Btn("Keep", { confirmDelete = null }, kind = BtnKind.Ghost, height = 40.dp) })
        }
        confirmTest?.let { id ->
            AlertDialog(onDismissRequest = { confirmTest = null }, containerColor = C.Raised,
                title = { Text("Test run", style = T.title) },
                text = { Text("Run the actions now. Check the conditions first, or run them regardless?", style = T.body, color = C.Sub) },
                confirmButton = { Btn("Check conditions", { vm.testRun(id, false); confirmTest = null; toast(ctx, "Test run started · see Activity") }, height = 40.dp) },
                dismissButton = { Btn("Run anyway", { vm.testRun(id, true); confirmTest = null; toast(ctx, "Test run started · see Activity") }, kind = BtnKind.Ghost, height = 40.dp) })
        }
    }
}

private fun Rule.findBlockSafe(uid: String) = allBlocks().any { it.uid == uid }

private fun toast(ctx: android.content.Context, s: String) = Toast.makeText(ctx, s, Toast.LENGTH_SHORT).show()

private fun pinShortcut(ctx: android.content.Context, r: Rule) {
    if (!ShortcutManagerCompat.isRequestPinShortcutSupported(ctx)) { toast(ctx, "Your launcher doesn't support shortcuts"); return }
    val i = Intent(ctx, ShortcutActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("rule", r.id)
    val info = ShortcutInfoCompat.Builder(ctx, "rule-${r.id}")
        .setShortLabel(r.name.ifBlank { "Relay rule" }.take(24))
        .setIcon(IconCompat.createWithResource(ctx, R.mipmap.ic_launcher))
        .setIntent(i).build()
    ShortcutManagerCompat.requestPinShortcut(ctx, info, null)
    if (r.triggers.none { it.type == "manual" }) toast(ctx, "The shortcut runs this rule's actions (conditions still apply)")
}
