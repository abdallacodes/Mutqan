package com.example.mutqan.domain.recite

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import dalvik.system.BaseDexClassLoader
import dev.tilawa.Passage
import dev.tilawa.SessionPolicy
import dev.tilawa.Tilawa
import dev.tilawa.TilawaOptions
import dev.tilawa.TilawaSession
import kotlinx.coroutines.CancellationException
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

/**
 * The one recitation listener of the app (Tilawa v6, on the device: nothing it hears leaves the phone). Loading it takes a
 * second or more and it holds some 200 MB, so it is prepared as soon as a page where the user may recite is on the screen
 * ([KeepReciteEngineReady]), stays loaded while they are there, and is let go [IDLE_MS] after they go to another page,
 * [HIDDEN_MS] after they leave the app, or at once when Android asks for memory.
 *
 * Its files come only when the user asks for them ([download]); until then it does nothing.
 *
 * Everything here runs on the main thread; the engine works on a thread of its own.
 */
object ReciteEngine {

    sealed interface State {
        /** Not loaded: its files may or may not be here ([ReciteFiles.areHere]). */
        data object Off : State
        data class Downloading(val bytes: Long) : State
        data object Preparing : State
        data class Ready(val tookMs: Long) : State
        data class Failed(val message: String, val downloading: Boolean) : State
    }

    private const val TAG = "ReciteEngine"
    private const val IDLE_MS = 3 * 60_000L
    /** Short, because Android soon freezes an app nobody sees (seen on a Pixel after about a minute), and its timers with it. */
    private const val HIDDEN_MS = 30_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = _state.asStateFlow()

    private var holders = 0
    private var engine: Deferred<Tilawa>? = null
    private var downloading: Job? = null
    private var idle: Job? = null
    private var closing: Job? = null
    private var watchingMemory = false
    private var supported: Boolean? = null

    /** Whether this copy of the app has the listener's native code for this phone. 32-bit phones do not get it. */
    fun isSupported(context: Context): Boolean = supported ?: run {
        val loader = context.applicationContext.classLoader as? BaseDexClassLoader
        (loader?.findLibrary("onnxruntime") != null && loader.findLibrary("tilawa") != null).also { supported = it }
    }

    /** A page where the user may recite is on the screen. */
    fun hold(context: Context) {
        holders++
        idle?.cancel()
        idle = null
        if (engine == null && isSupported(context) && ReciteFiles.areHere(context)) prepare(context)
    }

    /** That page is gone, or the app went to the background. */
    fun letGo() {
        holders = (holders - 1).coerceAtLeast(0)
        closeAfter(IDLE_MS)
    }

    private fun closeAfter(ms: Long) {
        if (holders > 0 || engine == null) return
        idle?.cancel()
        idle = scope.launch {
            delay(ms)
            close()
        }
    }

    /** Fetches the files, going on when the page is left, and then loads the engine if a page still wants it. */
    fun download(context: Context) {
        if (downloading?.isActive == true) return
        val app = context.applicationContext
        _state.value = State.Downloading(0)
        downloading = scope.launch {
            try {
                ReciteFiles.download(app) { bytes -> if (downloading?.isActive == true) _state.value = State.Downloading(bytes) }
                _state.value = State.Off
                if (holders > 0) prepare(app)
            } catch (e: CancellationException) {
                _state.value = State.Off
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "download failed", e)
                _state.value = State.Failed(e.message ?: e.javaClass.simpleName, downloading = true)
            }
        }
    }

    fun cancelDownload() {
        downloading?.cancel()
    }

    /** Frees the space its files take. */
    fun deleteFiles(context: Context) {
        cancelDownload()
        close()
        val app = context.applicationContext
        val before = closing
        closing = scope.launch {
            before?.join()
            withContext(Dispatchers.IO) { ReciteFiles.delete(app) }
        }
    }

    /** Loads the engine, whose files must be here. Calling it again returns the same engine. */
    private fun prepare(context: Context): Deferred<Tilawa> {
        engine?.let { return it }
        val app = context.applicationContext
        watchMemory(app)
        val result = CompletableDeferred<Tilawa>()
        engine = result
        _state.value = State.Preparing
        val before = closing
        scope.launch {
            // Never two engines in memory: one still being let go finishes first.
            before?.join()
            val start = SystemClock.elapsedRealtime()
            try {
                // It sends its makers counts of its use unless told not to.
                val made = withContext(Dispatchers.Default) { Tilawa.create(app, TilawaOptions(telemetry = false)) }
                result.complete(made)
                val took = SystemClock.elapsedRealtime() - start
                Log.i(TAG, "ready in $took ms")
                if (engine === result) _state.value = State.Ready(took)
            } catch (e: Exception) {
                Log.w(TAG, "could not be loaded", e)
                result.completeExceptionally(e)
                if (engine === result) {
                    engine = null
                    _state.value = State.Failed(e.message ?: e.javaClass.simpleName, downloading = false)
                }
            }
        }
        return result
    }

    /** Starts listening for a passage. The caller pushes the sound, then ends or disposes the session. */
    suspend fun start(context: Context, passage: Passage, policy: SessionPolicy? = null): TilawaSession =
        prepare(context).await().startMemorization(passage, policy)

    /** Gives the memory back. An engine still loading is let go as soon as it has loaded. */
    private fun close() {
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
