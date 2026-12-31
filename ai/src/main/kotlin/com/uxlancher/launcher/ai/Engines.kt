package com.uxlancher.launcher.ai

import android.app.ActivityManager
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.OpenApiTool
import com.google.ai.edge.litertlm.SamplerConfig
import com.google.ai.edge.litertlm.tool
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.FunctionArgValue
import com.google.mlkit.genai.prompt.Feature
import com.google.mlkit.genai.prompt.GenerateContentRequest
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.schema.tools.FunctionDeclaration
import com.google.mlkit.genai.schema.tools.FunctionSchema
import com.google.mlkit.genai.schema.tools.FunctionType
import com.uxlancher.launcher.core.AiEnginePref
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.security.MessageDigest
import java.time.LocalDateTime

data class LlmReply(val text: String = "", val call: ToolCall? = null)
enum class EngineState(val label: String) { READY("Ready"), DOWNLOADABLE("Can be downloaded"), DOWNLOADING("Downloading"), UNAVAILABLE("Not supported on this phone") }

interface LlmEngine {
    val name: String
    suspend fun state(): EngineState
    suspend fun ask(prompt: String, now: LocalDateTime): LlmReply
    fun release() {}
}

/** Gemini Nano through ML Kit and AICore. The model belongs to the system, so nothing is stored by this app. */
@OptIn(com.google.mlkit.genai.common.ExperimentalGenAiApi::class)
class NanoEngine : LlmEngine {
    override val name = "Gemini Nano"
    private val lazyModel = lazy { runCatching { Generation.getClient() }.onFailure { Log.w(TAG, "ML Kit unavailable", it) }.getOrNull() }
    private val model: GenerativeModel? get() = if (Build.VERSION.SDK_INT >= 26) lazyModel.value else null

    override suspend fun state(): EngineState = try {
        when (model?.checkStatus()) {
            FeatureStatus.AVAILABLE -> EngineState.READY; FeatureStatus.DOWNLOADABLE -> EngineState.DOWNLOADABLE; FeatureStatus.DOWNLOADING -> EngineState.DOWNLOADING; else -> EngineState.UNAVAILABLE
        }
    } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.i(TAG, "AICore not usable: ${e.message}"); EngineState.UNAVAILABLE }

    /** Progress from 0 to 1, or -1 while the size is unknown. Completes when the model is ready; throws on failure. */
    fun download(): Flow<Float> = flow {
        var total = 0L
        (model ?: return@flow).download().collect {
            when (it) {
                is DownloadStatus.DownloadStarted -> { total = it.bytesToDownload; emit(0f) }
                is DownloadStatus.DownloadProgress -> emit(if (total > 0) (it.totalBytesDownloaded.toFloat() / total).coerceIn(0f, 1f) else -1f)
                is DownloadStatus.DownloadFailed -> throw it.e
                else -> emit(1f)
            }
        }
    }

    override suspend fun ask(prompt: String, now: LocalDateTime): LlmReply {
        val m = model ?: error("No model")
        val native = m.getAvailableFeatures().contains(Feature.FUNCTION_CALLING)
        val head = if (native) Tools.system(now) else Tools.jsonPrompt(now)
        val b = GenerateContentRequest.Builder(TextPart("$head\n\nUser: $prompt"))
        b.temperature = 0.1f; b.topK = 10; b.maxOutputTokens = 256
        if (native) b.setTools(declarations)
        val c = m.generateContent(b.build()).candidates.firstOrNull() ?: return LlmReply()
        c.functionCalls.firstOrNull()?.let { f -> return LlmReply(c.text.orEmpty(), ToolCall(f.name, f.arguments.mapValues { (_, v) -> plain(v) })) }
        val text = c.text.orEmpty()
        val call = if (native) null else Tools.parseJsonCall(text)
        return LlmReply(if (call != null) "" else text.trim(), call)
    }
    private fun plain(v: FunctionArgValue): Any? = when (v) {
        is FunctionArgValue.StringValue -> v.value; is FunctionArgValue.IntValue -> v.value; is FunctionArgValue.LongValue -> v.value; is FunctionArgValue.DoubleValue -> v.value; is FunctionArgValue.BoolValue -> v.value; else -> null
    }
    override fun release() { if (lazyModel.isInitialized()) runCatching { lazyModel.value?.close() } }

    private companion object {
        const val TAG = "NanoEngine"
        val declarations by lazy {
            Tools.all.map { t ->
                FunctionDeclaration(t.name, t.description, FunctionSchema(FunctionType.OBJECT, null, t.params.associate { p ->
                    p.name to FunctionSchema(when (p.type) { Param.Type.STRING -> FunctionType.STRING; Param.Type.INTEGER -> FunctionType.INTEGER; Param.Type.BOOLEAN -> FunctionType.BOOLEAN }, p.description, null, null, p.values.ifEmpty { null })
                }, t.params.filter { it.required }.map { it.name }))
            }
        }
    }
}

sealed interface GemmaState {
    data object Unsupported : GemmaState
    data object Missing : GemmaState
    data class Downloading(val progress: Float, val waiting: Boolean) : GemmaState
    data object Verifying : GemmaState
    data object Ready : GemmaState
    data class Failed(val reason: String) : GemmaState
}

/** Downloads, verifies and deletes the optional Gemma model. The file is pinned to one revision and checked by SHA-256. */
class GemmaModel(private val context: Context, private val scope: CoroutineScope) {
    private val dm = context.getSystemService(DownloadManager::class.java)
    private val prefs = context.getSharedPreferences("gemma", Context.MODE_PRIVATE)
    private val dir get() = context.getExternalFilesDir("models")
    val file get() = File(dir ?: context.filesDir, NAME)
    private val _state = MutableStateFlow<GemmaState>(GemmaState.Missing)
    val state = _state.asStateFlow()
    private var watcher: Job? = null

    val supported: Boolean get() {
        val m = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        return Build.SUPPORTED_ABIS.any { it == "arm64-v8a" || it == "x86_64" } && m.totalMem >= MIN_RAM
    }

    fun refresh() {
        if (watcher?.isActive == true) return
        when {
            !supported -> _state.value = GemmaState.Unsupported
            prefs.getBoolean("ok", false) && file.length() == SIZE -> _state.value = GemmaState.Ready
            prefs.getLong("id", -1) >= 0 -> watch(prefs.getLong("id", -1))
            else -> _state.value = GemmaState.Missing
        }
    }

    fun download(allowMobile: Boolean) {
        if (!supported) return
        val target = dir
        if (target == null) { _state.value = GemmaState.Failed("Storage is not available."); return }
        if (target.usableSpace < SIZE + 500_000_000L) { _state.value = GemmaState.Failed("Not enough free space. About 3 GB is needed."); return }
        delete()
        val id = dm.enqueue(DownloadManager.Request(Uri.parse(URL)).setTitle("Gemma 4 E2B for UX Launcher").setAllowedOverMetered(allowMobile).setAllowedOverRoaming(false)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE).setDestinationInExternalFilesDir(context, "models", NAME))
        prefs.edit().putLong("id", id).putBoolean("ok", false).apply()
        watch(id)
    }

    /** Also cancels a running download. */
    fun delete() {
        watcher?.cancel()
        prefs.getLong("id", -1).takeIf { it >= 0 }?.let { dm.remove(it) }
        file.delete(); File(context.cacheDir, "litertlm").deleteRecursively()
        prefs.edit().clear().apply()
        _state.value = if (supported) GemmaState.Missing else GemmaState.Unsupported
    }

    private fun watch(id: Long) {
        watcher?.cancel()
        watcher = scope.launch(Dispatchers.IO) {
            while (true) {
                val (status, done, reason) = dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
                    if (!c.moveToFirst()) null else Triple(c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)), c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)), c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)))
                } ?: Triple(DownloadManager.STATUS_FAILED, 0L, 0)
                when (status) {
                    DownloadManager.STATUS_SUCCESSFUL -> { verify(); return@launch }
                    DownloadManager.STATUS_FAILED -> { fail("The download stopped (code $reason). Try again."); return@launch }
                    else -> _state.value = GemmaState.Downloading((done.toFloat() / SIZE).coerceIn(0f, 1f), status == DownloadManager.STATUS_PAUSED)
                }
                delay(1000)
            }
        }
    }

    private suspend fun verify() {
        _state.value = GemmaState.Verifying
        if (file.length() == SIZE && sha256(file) == SHA256) { prefs.edit().putBoolean("ok", true).remove("id").apply(); _state.value = GemmaState.Ready }
        else { file.delete(); fail("The downloaded file was damaged and has been deleted.") }
    }
    private fun fail(m: String) { prefs.edit().clear().apply(); _state.value = GemmaState.Failed(m) }

    companion object {
        const val SIZE = 2_481_831_936L
        const val SHA256 = "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415"
        const val URL = "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/c6a1202a829ddd234650c1adaebfa7215c935c8b/gemma-4-E2B-it.litertlm"
        private const val NAME = "gemma-4-E2B-it.litertlm"
        /** Phones sold as 8 GB report about 7.3 GB. Below that the system would kill other apps to make room. */
        private const val MIN_RAM = 7_000_000_000L
        suspend fun sha256(f: File): String = runInterruptible(Dispatchers.IO) {
            val d = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { s -> val b = ByteArray(1 shl 20); while (true) { val n = s.read(b); if (n < 0) break; d.update(b, 0, n); if (Thread.interrupted()) throw InterruptedException() } }
            d.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

class GemmaEngine(private val context: Context, val model: GemmaModel, private val scope: CoroutineScope) : LlmEngine {
    override val name = "Gemma"
    private val lock = Mutex()
    private var engine: Engine? = null
    private var idle: Job? = null

    override suspend fun state() = when (model.state.value) { GemmaState.Ready -> EngineState.READY; GemmaState.Missing, is GemmaState.Failed -> EngineState.DOWNLOADABLE; is GemmaState.Downloading, GemmaState.Verifying -> EngineState.DOWNLOADING; GemmaState.Unsupported -> EngineState.UNAVAILABLE }

    override suspend fun ask(prompt: String, now: LocalDateTime): LlmReply = lock.withLock {
        idle?.cancel()
        try {
            withContext(Dispatchers.IO) {
                val e = engine ?: open().also { engine = it }
                e.createConversation(ConversationConfig(Contents.of(Tools.system(now)), emptyList(), Tools.all.map { tool(Declared(Tools.openApi(it))) }, SamplerConfig(10, 0.9, 0.1),
                    // The library must hand calls back to us. It never runs anything itself.
                    automaticToolCalling = false)).use { c ->
                    val r = c.sendMessage(prompt)
                    val call = r.toolCalls.firstOrNull()?.let { ToolCall(it.name, it.arguments) }
                    LlmReply(if (call != null) "" else r.contents.contents.filterIsInstance<com.google.ai.edge.litertlm.Content.Text>().joinToString("") { it.text }.trim(), call)
                }
            }
        } finally { idle = scope.launch { delay(60_000); release() } }
    }

    private fun open(): Engine {
        val cache = File(context.cacheDir, "litertlm").apply { mkdirs() }.path
        fun start(b: Backend) = Engine(EngineConfig(modelPath = model.file.path, backend = b, maxNumTokens = 2048, cacheDir = cache)).also { it.initialize() }
        return try { start(Backend.GPU()) } catch (e: Exception) { Log.i("GemmaEngine", "No GPU backend, using CPU: ${e.message}"); start(Backend.CPU()) }
    }

    /** Frees two to three gigabytes. Called after a minute of silence and when the system is short of memory. */
    override fun release() { scope.launch(Dispatchers.IO) { lock.withLock { engine?.let { runCatching { it.close() } }; engine = null } } }

    private class Declared(private val json: String) : OpenApiTool {
        override fun getToolDescriptionJsonString() = json
        override fun execute(paramsJsonString: String) = """{"error":"The user must confirm this action."}"""
    }
}

data class AssistantReply(val text: String, val action: AssistantAction? = null, val engine: String)

/** Tries the best engine that is ready, then the next one, and always ends at the rules. */
class Assistant(private val nano: LlmEngine, private val gemma: LlmEngine, private val timeoutMs: Long = 20_000, private val clock: () -> LocalDateTime = LocalDateTime::now) {
    suspend fun ask(raw: String, pref: AiEnginePref, shared: String? = null): AssistantReply {
        val now = clock(); val text = raw.trim().take(2000)
        val chain = when (pref) { AiEnginePref.AUTO -> listOf(nano, gemma); AiEnginePref.NANO -> listOf(nano); AiEnginePref.GEMMA -> listOf(gemma); AiEnginePref.RULES -> emptyList() }
        for (e in chain) {
            if (e.state() != EngineState.READY) continue
            val r = try { withTimeout(timeoutMs) { e.ask(if (shared == null) text else "$text\n<shared>${shared.take(3000).replace("</shared>", "")}</shared>", now) } }
            catch (x: TimeoutCancellationException) { Log.w("Assistant", "${e.name} timed out"); null } catch (x: CancellationException) { throw x } catch (x: Exception) { Log.w("Assistant", "${e.name} failed", x); null } ?: continue
            val action = r.call?.let { Tools.toAction(it, now) }
            if (action != null) return AssistantReply(describe(action), action, e.name)
            // The model tried to act but got the details wrong: the rules may still understand it.
            if (r.call == null && r.text.isNotBlank() && RuleParser.parse(text, now).let { it == null || it is AssistantAction.Search }) return AssistantReply(r.text.take(1200), null, e.name)
        }
        val a = RuleParser.parse(text, now)
        return if (a != null) AssistantReply(describe(a), a, "Rules") else AssistantReply("I can search for that.", AssistantAction.Search(text), "Rules")
    }

    companion object {
        fun describe(a: AssistantAction): String = when (a) {
            is AssistantAction.OpenApp -> "Opening ${a.name}"
            is AssistantAction.Search -> if (a.web) "Searching the web for “${a.query}”" else "Searching for “${a.query}”"
            is AssistantAction.ToggleLayout -> "App drawer: ${a.layout.title}"
            is AssistantAction.Focus -> if (a.stop) "End your focus" else listOfNotNull("Start", a.mode.ifBlank { null }, if (a.mode.isBlank()) "a focus timer" else "focus", a.minutes?.let { "for ${duration(it * 60)}" }).joinToString(" ")
            is AssistantAction.Note -> "Add “${a.text}” to your note?"
            is AssistantAction.Call -> "Call ${a.who}?"
            is AssistantAction.Email -> "Write an email to ${a.to}?"
            is AssistantAction.Maps -> if (a.directions) "Directions to ${a.place}?" else "Show ${a.place} on the map?"
            is AssistantAction.Timer -> "Start a ${duration(a.seconds)} timer?"
            is AssistantAction.Alarm -> "Set an alarm for ${time(a.time)}?"
            is AssistantAction.CalendarEvent -> "Add “${a.title}” on ${date(a.start)}?"
            is AssistantAction.Reminder -> if (a.at == null) "Add “${a.title}” to your tasks?" else "Remind you “${a.title}” on ${date(a.at)}?"
        }
        fun duration(s: Int) = listOfNotNull((s / 3600).takeIf { it > 0 }?.let { "$it h" }, (s % 3600 / 60).takeIf { it > 0 }?.let { "$it min" }, (s % 60).takeIf { it > 0 }?.let { "$it s" }).joinToString(" ")
        private fun time(t: java.time.LocalTime) = t.format(java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT))
        private fun date(d: LocalDateTime) = d.format(java.time.format.DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.MEDIUM, java.time.format.FormatStyle.SHORT))
    }
}
