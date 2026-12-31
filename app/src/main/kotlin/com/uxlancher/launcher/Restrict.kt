package com.uxlancher.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.app.PendingIntent
import android.app.Application
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.AlarmClock
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.uxlancher.launcher.core.*
import com.uxlancher.launcher.design.*
import com.uxlancher.launcher.widgets.AppIcon
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Applies focus filters, daily limits and app locks. Opening from Home always passes [check]. What is opened elsewhere is only
 * seen by the accessibility service of the sideload build, through [front].
 */
class Enforcer(private val app: Application, private val g: Graph) {
    /** The phone stays visible in every focus. */
    val alwaysShown: Set<String> by lazy { setOfNotNull(app.getSystemService(TelecomManager::class.java)?.defaultDialerPackage) }
    /** Never closed or held back, whatever the rules say: calls, alarms, settings, keyboards and this launcher. */
    private val never: Set<String> by lazy {
        val pm = app.packageManager; fun of(i: Intent) = pm.resolveActivity(i, 0)?.activityInfo?.packageName
        alwaysShown + setOfNotNull(app.packageName, of(Intent(Settings.ACTION_SETTINGS)), of(Intent(AlarmClock.ACTION_SHOW_ALARMS)), of(Intent(Intent.ACTION_DIAL)), if (Build.VERSION.SDK_INT >= 29) app.getSystemService(TelecomManager::class.java)?.systemDialerPackage else null) + keyboards()
    }
    private fun keyboards() = runCatching { app.getSystemService(InputMethodManager::class.java).enabledInputMethodList.map { it.packageName } }.getOrDefault(emptyList()).toSet()
    fun canRestrict(pkg: String) = pkg !in never
    private val unlocked = HashSet<String>(); private var last: String? = null; private var watch: Job? = null

    fun start() { g.scope.launch { g.focus.state.filterNotNull().map { s -> s.rules.isNotEmpty() || s.modes.any { it.filter != AppFilter.ALL } && s.session != null }.distinctUntilChanged().collect(Flavor::watch) }
        // A focus that starts by itself, or a changed rule, also holds for the app that is open right now.
        g.scope.launch { g.focus.state.filterNotNull().map { s -> Triple(s.limiting, s.rules, s.passes) }.distinctUntilChanged().collect { if (Flavor.enforcing()) last?.let { front(it, false) } } } }

    fun info(key: String) = g.home.value?.apps?.get(key)
    suspend fun gate(a: AppInfo, fromFront: Boolean = false): Gate? {
        val s = g.focus.state.value ?: return null; val pkg = a.key.pkg; if (pkg in never) return null
        // Known without asking for the screen time, so a strict focus closes an app at once.
        FocusEngine.gate(s, a.key.toString(), a.category, System.currentTimeMillis(), null, true)?.let { if (it is Gate.Focus) return it }
        val used = if ((s.rules[pkg]?.minutes ?: 0) > 0) g.screenTime.today()?.byApp?.get(pkg) ?: if (g.screenTime.allowed()) 0L else null else null
        return FocusEngine.gate(s, a.key.toString(), a.category, System.currentTimeMillis(), used, fromFront && pkg in unlocked)
    }
    /** Opens at once where no rule can apply, so that the animation starts without a delay. */
    fun check(a: AppInfo, open: () -> Unit, block: () -> Unit) {
        val s = g.focus.state.value; if (s == null || s.rules[a.key.pkg] == null && s.limiting?.filter.let { it == null || it == AppFilter.ALL }) { open(); return }
        g.scope.launch { val x = gate(a); if (x == null) open() else if (x is Gate.Focus && x.mode.strict) tell(a) else block() }
    }
    fun unlock(pkg: String) { unlocked += pkg }

    /** Looks again when the limit or the extra time of the opened app runs out. */
    fun opened(a: AppInfo) {
        watch?.cancel(); last = a.key.pkg; val s = g.focus.state.value ?: return; val pkg = a.key.pkg
        val rule = s.rules[pkg]; val pass = s.passes[pkg]; if (pkg in never || (rule?.minutes ?: 0) == 0 && pass == null) return
        watch = g.scope.launch {
            while (true) {
                val now = System.currentTimeMillis(); val x = g.focus.state.value ?: return@launch
                val until = (x.passes[pkg] ?: 0) - now; val used = g.screenTime.today(0)?.byApp?.get(pkg) ?: 0
                val left = if (until > 0) until else (x.rules[pkg]?.minutes ?: 0).takeIf { it > 0 && g.screenTime.allowed() }?.let { it * 60_000L - used } ?: 0
                if (left > 0) { delay(left + 500); continue }
                val why = gate(a, true) ?: return@launch
                if (Flavor.enforcing()) { if (last == pkg) stop(a, why) } else if (g.screenTime.today(0)?.front == pkg) g.focus.tellTimeIsUp(a.label)
                return@launch
            }
        }
    }

    /** The service was just turned on or restarted: nothing has told it yet which app is open. */
    fun connected() { g.scope.launch { g.screenTime.today(0)?.front?.let { if (last == null && it != app.packageName) front(it, false) } } }

    /** Another app came to the front. Only called while the user has the service on and a rule is in use. */
    fun front(pkg: String, own: Boolean) {
        if (pkg == "com.android.systemui" || pkg in keyboards()) return
        if (own) { last = null; return }
        if (pkg != last) { unlocked.removeAll { it != pkg }; watch?.cancel(); last = pkg }
        g.scope.launch {
            // Right after a start, the list of apps may still be loading.
            // An app which was installed a moment ago takes a little longer to appear there.
            val a = withTimeoutOrNull(4000) { g.home.mapNotNull { m -> m?.apps?.values?.filter { it.key.pkg == pkg }?.minByOrNull { it.isWork } }.first() } ?: return@launch
            val why = gate(a, true)
            if (why != null) { if (last == pkg) stop(a, why) } else if (last == pkg) opened(a)
        }
    }
    private fun stop(a: AppInfo, why: Gate) { if (why is Gate.Focus && why.mode.strict) close(a) else show(a) }

    /**
     * The closest thing to "force stop" that Android allows an app: Home comes to the front at once, and what the other app
     * left running is ended where the system still permits it (up to Android 13).
     */
    private fun close(a: AppInfo) {
        val pkg = a.key.pkg; tell(a)
        g.scope.launch {
            // Some apps open a second screen of their own while they start, so look again.
            repeat(6) { n ->
                if (last != pkg) return@repeat
                // Without the hint that the user is leaving, a video does not shrink into a floating window.
                if (n % 2 == 0) runCatching { (Flavor.context() ?: app).startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)) } else Flavor.goHome()
                delay(500)
            }
            Flavor.endInBackground(app, pkg)
        }
    }
    private var told = 0L
    private fun tell(a: AppInfo) {
        val s = g.focus.state.value ?: return; val now = System.currentTimeMillis(); if (now - told < 2500) return; told = now
        val end = FocusEngine.endsAt(s, now)?.let { " until ${android.text.format.DateFormat.getTimeFormat(app).format(java.util.Date(it))}" }.orEmpty()
        app.toast("${g.home.value?.label(a) ?: a.label} is closed$end. ${s.mode?.name ?: "Focus"} is on.")
    }
    private fun show(a: AppInfo) { val i = BlockActivity.intent(app, a.key.toString(), null); (Flavor.context() ?: app).startActivity(i) }
}

/** Asks for the phone's own fingerprint, face or PIN. With no screen lock set up there is nothing to ask for. */
fun confirmScreenLock(a: Activity, title: String, ok: () -> Unit) {
    if (!a.getSystemService(KeyguardManager::class.java).isDeviceSecure) { a.toast("Set up a screen lock in Android's settings first."); return }
    if (Build.VERSION.SDK_INT >= 28) {
        val b = BiometricPrompt.Builder(a).setTitle(title)
        if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        else if (Build.VERSION.SDK_INT == 29) @Suppress("DEPRECATION") b.setDeviceCredentialAllowed(true)
        else { credential(a, title, ok); return }
        b.build().authenticate(CancellationSignal(), a.mainExecutor, object : BiometricPrompt.AuthenticationCallback() { override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) = ok() })
    } else credential(a, title, ok)
}
private fun credential(a: Activity, title: String, ok: () -> Unit) {
    @Suppress("DEPRECATION") val i = a.getSystemService(KeyguardManager::class.java).createConfirmDeviceCredentialIntent(title, null) ?: return
    val r = (a as ComponentActivity).activityResultRegistry; var l: androidx.activity.result.ActivityResultLauncher<Intent>? = null
    l = r.register("lock", androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { l?.unregister(); if (it.resultCode == Activity.RESULT_OK) ok() }; l.launch(i)
}

/** Stands in front of an app that is restricted now. */
class BlockActivity : ComponentActivity() {
    private var key by mutableStateOf(""); private var shortcut: String? = null
    override fun onCreate(b: Bundle?) { super.onCreate(b); fullBleed(); read(intent); setContent { Themed(graph, home = true) { s -> Screen(s) } } }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); read(i) }
    private fun read(i: Intent) { key = i.getStringExtra("app").orEmpty(); shortcut = i.getStringExtra("shortcut") }
    private fun home() { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() }
    private fun open(a: AppInfo) {
        val id = shortcut; val done = if (id != null) graph.apps.launchShortcut(a.key.pkg, id, a.userHandle, null, null) else graph.apps.launch(a.key, null, null)
        if (done) graph.enforcer.opened(a) else toast("This app cannot be opened right now."); finish()
    }

    @Composable private fun Screen(s: LauncherSettings) {
        val g = graph; val m by g.home.collectAsState(); val a = m?.apps?.get(key); val b = rememberBackdrop(); val ux = LocalUx.current; BackHandler { home() }; BarColours(this, ux.dark)
        // Null while it is being looked up.
        var gate by remember(key) { mutableStateOf<Result<Gate?>?>(null) }
        LaunchedEffect(key, a != null) { if (a != null) { val x = g.enforcer.gate(a); gate = Result.success(x); if (x == null) open(a) } else if (m != null) finish() }
        CompositionLocalProvider(LocalBackdrop provides if (s.wallpaper == "system") null else b, LocalGlass provides GlassConfig(s.glass, s.glassBlur, s.glassRefraction, s.glassMilk)) {
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                Box(Modifier.fillMaxSize().backdropSource(b)) { WallpaperView(if (s.wallpaper == "system") "preset:silk" else s.wallpaper) }
                val x = gate?.getOrNull(); if (a == null || x == null) return@Box
                BlockCard(x, m!!.label(a), { AppIcon(a, 72.dp) }, ::home, if (x is Gate.Focus) ({ openFocus(); finish() }) else null) { minutes ->
                    if (x == Gate.Lock) confirmScreenLock(this@BlockActivity, "Open ${m!!.label(a)}") { g.enforcer.unlock(a.key.pkg); open(a) }
                    // A lock on top of another rule is still asked for.
                    else g.scope.launch { g.focus.allow(a.key.pkg, minutes); val next = g.enforcer.gate(a); if (next == null) open(a) else gate = Result.success(next) }
                }
            }
        }
    }
    companion object { fun intent(c: Context, key: String, shortcut: String?): Intent = Intent(c, BlockActivity::class.java).putExtra("app", key).putExtra("shortcut", shortcut).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
}

@Composable
fun BlockCard(gate: Gate, name: String, icon: @Composable () -> Unit, onHome: () -> Unit, onFocus: (() -> Unit)?, onOpen: (Int) -> Unit) {
    val ux = LocalUx.current; val wait = FocusEngine.patience(gate); var left by remember(gate) { mutableIntStateOf(wait ?: 0) }
    LaunchedEffect(gate) { while (left > 0) { delay(1000); left-- } }
    GlassCard(Modifier.padding(24.dp).widthIn(max = 440.dp).fillMaxWidth(), 38.dp, ux.glassStrong) {
        Column(Modifier.padding(26.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
            icon()
            Text(when (gate) { is Gate.Focus -> "$name can wait"; is Gate.Limit -> "That is enough $name for today"; Gate.Lock -> "$name is locked"; Gate.Pause -> "Take a breath" }, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
            Text(when (gate) { is Gate.Focus -> "${gate.mode.name} is on, and this app is not part of it."; is Gate.Limit -> "You used it for ${FocusStats.duration(gate.usedMinutes)}. Your limit is ${FocusStats.duration(gate.rule.minutes)} a day."; Gate.Lock -> "Use your fingerprint, face or PIN to open it."; Gate.Pause -> "Do you really want to open $name now?" }, color = ux.inkSoft, textAlign = TextAlign.Center)
            if (wait != null && wait > 0 && left > 0) GlassRing({ 1f - left / wait.toFloat() }, modeColour((gate as? Gate.Focus)?.mode?.colour ?: 0), Modifier.size(92.dp), 8.dp) { Text("$left", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium) }
            PillButton("Back to Home", Modifier.fillMaxWidth(), onClick = onHome)
            when {
                gate == Gate.Lock -> PillButton("Unlock", Modifier.fillMaxWidth(), Glyphs.Lock, primary = false) { onOpen(0) }
                wait == null -> { Text(if (gate is Gate.Limit) "No extra time today: you made this limit strict." else "This focus is locked. End it first to open other apps.", color = ux.inkSoft, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center); if (gate is Gate.Focus && onFocus != null) PillButton("Open focus", Modifier.fillMaxWidth(), Glyphs.Focus, primary = false, onClick = onFocus) }
                gate == Gate.Pause -> PillButton("Open $name", Modifier.fillMaxWidth(), primary = false, enabled = left == 0) { onOpen(15) }
                else -> Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) { for (n in listOf(5, 15)) PillButton("$n more min", Modifier.weight(1f), primary = false, enabled = left == 0) { onOpen(n) } }
            }
        }
    }
}

/** Quick settings tile: shows the running focus and opens the panel. */
class FocusTile : TileService() {
    override fun onStartListening() { val s = graph.focus.state.value; qsTile?.apply { val m = s?.mode; val on = m != null || s?.timer != null; state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE; label = m?.name ?: getString(R.string.focus_tile); if (Build.VERSION.SDK_INT >= 29) subtitle = if (on) "On" else "Off"; updateTile() } }
    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val i = Intent(this, MainActivity::class.java).setAction(FocusRepository.ACTION_OPEN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 7, i, PendingIntent.FLAG_IMMUTABLE)) else @Suppress("DEPRECATION") startActivityAndCollapse(i)
    }
}
