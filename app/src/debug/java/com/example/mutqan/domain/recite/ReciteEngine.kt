package com.example.mutqan.domain.recite

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import dev.tilawa.DownloadProgress
import dev.tilawa.Passage
import dev.tilawa.SessionPolicy
import dev.tilawa.Tilawa
import dev.tilawa.TilawaOptions
import dev.tilawa.TilawaSession
import dev.tilawa.WordRef
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The one recitation listener of the app (Tilawa v6, on the device). Loading it takes seconds and it holds 100 MB or more,
 * so it is prepared as soon as a page where the user may recite is on the screen ([KeepReciteEngineReady]), stays loaded
 * while they are there, and is let go [IDLE_MS] after they go to another page, [HIDDEN_MS] after they leave the app, or at
 * once when Android asks for memory.
 *
 * It never downloads by itself: [hold] prepares only what is already on the phone. [prepare] is what the user's own
 * "download" button calls.
 *
 * Everything here runs on the main thread; the engine works on a thread of its own.
 */
object ReciteEngine {

    sealed interface State {
        data object Off : State
        /** [totalBytes] is 0 when nothing is being downloaded, only loaded. */
        data class Preparing(val doneBytes: Long = 0, val totalBytes: Long = 0) : State
        data class Ready(val tookMs: Long) : State
        data class Failed(val message: String) : State
    }

    /** The two models and the verse sounds, in bytes, as Tilawa 3.0.0 lists them. */
    private val FILES = listOf(25_730_001L, 13_692_713L, 2_274_422L)
    val DOWNLOAD_BYTES = FILES.sum()
    private const val TAG = "ReciteEngine"
    private const val IDLE_MS = 3 * 60_000L
    /** Short, because Android soon freezes an app nobody sees (seen on a Pixel after about a minute), and its timers with it. */
    private const val HIDDEN_MS = 30_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = _state.asStateFlow()

    private var holders = 0
    private var engine: Deferred<Tilawa>? = null
    private var idle: Job? = null
    private var closing: Job? = null
    private var watchingMemory = false

    /** A 32-bit phone gets the app without the listener's native code: nothing of it is offered there. */
    val isSupported: Boolean get() = Process.is64Bit()

    fun isDownloaded(context: Context): Boolean {
        val sizes = File(context.noBackupFilesDir, "tilawa").walk().filter { it.isFile }.map { it.length() }.toSet()
        return sizes.containsAll(FILES)
    }

    /** A page where the user may recite is on the screen. */
    fun hold(context: Context) {
        holders++
        idle?.cancel()
        idle = null
        Log.i(TAG, "held by $holders, loaded=${engine != null}")
        if (engine == null && isSupported && isDownloaded(context)) prepare(context)
    }

    /** That page is gone, or the app went to the background. */
    fun letGo() {
        holders = (holders - 1).coerceAtLeast(0)
        Log.i(TAG, "left, held by $holders")
        closeAfter(IDLE_MS)
    }

    private fun closeAfter(ms: Long) {
        if (holders > 0 || engine == null) return
        idle?.cancel()
        Log.i(TAG, "let go in $ms ms")
        idle = scope.launch {
            delay(ms)
            close()
        }
    }

    /** Loads the engine, downloading its files first when they are missing. Calling it again returns the same engine. */
    fun prepare(context: Context): Deferred<Tilawa> {
        check(isSupported) { "The recitation listener needs a 64-bit phone" }
        engine?.let { return it }
        val app = context.applicationContext
        watchMemory(app)
        val result = CompletableDeferred<Tilawa>()
        engine = result
        _state.value = State.Preparing()
        val before = closing
        scope.launch {
            // Never two engines in memory: one still being let go finishes first.
            before?.join()
            val start = SystemClock.elapsedRealtime()
            val done = HashMap<String, Long>()
            try {
                val options = TilawaOptions(telemetry = false, onProgress = { p: DownloadProgress ->
                    // Called on a download thread.
                    scope.launch {
                        done[p.key] = p.loaded
                        if (engine === result && _state.value is State.Preparing) {
                            _state.value = State.Preparing(done.values.sum(), DOWNLOAD_BYTES)
                        }
                    }
                })
                val made = withContext(Dispatchers.Default) { Tilawa.create(app, options) }
                result.complete(made)
                val took = SystemClock.elapsedRealtime() - start
                Log.i(TAG, "ready in $took ms")
                if (engine === result) _state.value = State.Ready(took)
            } catch (e: Exception) {
                result.completeExceptionally(e)
                if (engine === result) {
                    engine = null
                    _state.value = State.Failed(e.message ?: e.javaClass.simpleName)
                }
            }
        }
        return result
    }

    /** Starts listening for a passage. The caller collects its events, then ends or disposes it. */
    suspend fun start(context: Context, passage: Passage, policy: SessionPolicy? = null): TilawaSession =
        prepare(context).await().startMemorization(passage, policy)

    /** Gives the memory back. An engine still loading is let go as soon as it has loaded. */
    fun close() {
        val old = engine ?: return
        Log.i(TAG, "let go")
        engine = null
        idle?.cancel()
        idle = null
        _state.value = State.Off
        closing = scope.launch { runCatching { old.await().dispose() } }
    }

    private fun watchMemory(app: Context) {
        if (watchingMemory) return
        watchingMemory = true
        app.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) {
                Log.i(TAG, "memory level $level, held by $holders")
                if (holders > 0) return
                if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) close()
                else if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) closeAfter(HIDDEN_MS)
            }

            override fun onConfigurationChanged(newConfig: Configuration) = Unit

            @Deprecated("Deprecated in Java")
            override fun onLowMemory() {
                if (holders == 0) close()
            }
        })
    }

    /**
     * The position in our Mushaf of a word Tilawa names. The two count the words of every verse alike but one: in 37:130
     * «إل ياسين» is one word here and two there.
     */
    fun wordPosition(ref: WordRef): Int = if (ref.surah == 37 && ref.ayah == 130) ref.word.coerceAtMost(3) else ref.word
}

/** Put on a page where the user may recite: the engine is prepared while the page is seen and let go some time after. */
@Composable
fun KeepReciteEngineReady() {
    val context = LocalContext.current
    LifecycleStartEffect(Unit) {
        ReciteEngine.hold(context)
        onStopOrDispose { ReciteEngine.letGo() }
    }
}
