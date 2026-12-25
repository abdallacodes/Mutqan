package com.example.mutqan.ui.recite

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Debug
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.mutqan.data.Palette
import com.example.mutqan.data.ThemeKey
import com.example.mutqan.domain.recite.KeepReciteEngineReady
import com.example.mutqan.domain.recite.ReciteEngine
import com.example.mutqan.quran.QuranRepository
import com.example.mutqan.quran.QuranWord
import com.example.mutqan.ui.components.PrimaryButton
import com.example.mutqan.ui.components.TonalButton
import com.example.mutqan.ui.theme.MutqanTheme
import com.example.mutqan.ui.theme.folioTypography
import dev.tilawa.Passage
import dev.tilawa.TilawaEvent
import dev.tilawa.WordRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

private const val RATE = 16_000
private const val CHUNK = RATE / 10

/** What one take cost. [behindMs] is the most audio that ever waited for the engine. */
data class TakeCost(val audioMs: Long = 0, val workMs: Long = 0, val behindMs: Long = 0, val slowestMs: Long = 0) {
    /** Work for one second of recitation. */
    val perSecondMs get() = if (audioMs == 0L) 0 else (workMs * 1000.0 / audioMs).roundToInt()
}

data class ReciteTrialState(
    val surah: String = "36",
    val from: String = "1",
    val to: String = "5",
    val words: List<QuranWord> = emptyList(),
    /** Surah, ayah and our word position. */
    val read: Set<Triple<Int, Int, Int>> = emptySet(),
    val review: Map<String, Pair<Triple<Int, Int, Int>, String>> = emptyMap(),
    val listening: Boolean = false,
    val cost: TakeCost? = null,
    val memoryMb: Int = 0,
    val error: String? = null,
)

/**
 * Debug builds only: tries the recitation listener by itself, before any page of the app uses it, and measures how long it
 * takes to get ready, how much work a second of recitation is and how much memory it holds. The audio is never stored.
 */
class ReciteTrialViewModel(app: Application) : AndroidViewModel(app) {
    private val quran = QuranRepository.getInstance(app)
    private val _state = MutableStateFlow(ReciteTrialState())
    val state = _state.asStateFlow()
    private var take: Job? = null
    @Volatile private var stopping = false

    /** A 16 kHz mono 16-bit WAV put there by adb (run-as), to measure without a microphone. */
    val clip = File(app.filesDir, "clip.wav")

    init { loadWords() }

    fun edit(surah: String = _state.value.surah, from: String = _state.value.from, to: String = _state.value.to) {
        _state.update { it.copy(surah = surah, from = from, to = to) }
        loadWords()
    }

    private fun passage(): Passage? {
        val s = _state.value
        val surah = s.surah.toIntOrNull()?.takeIf { it in 1..114 } ?: return null
        val from = s.from.toIntOrNull()?.takeIf { it >= 1 } ?: return null
        val to = s.to.toIntOrNull()?.takeIf { it >= from } ?: return null
        return Passage(surah, from, to)
    }

    private fun loadWords() {
        val p = passage()
        viewModelScope.launch {
            val words = withContext(Dispatchers.IO) {
                p?.let { (it.fromAyah..it.toAyah).flatMap { a -> quran.wordsOfAyah(it.surah, a) } }.orEmpty()
            }
            if (p == passage()) _state.update { it.copy(words = words, read = emptySet(), review = emptyMap(), cost = null) }
        }
    }

    fun measureMemory() {
        viewModelScope.launch {
            val mb = withContext(Dispatchers.Default) { Debug.MemoryInfo().also(Debug::getMemoryInfo).totalPss / 1024 }
            _state.update { it.copy(memoryMb = mb) }
            Log.i(TAG, "memory=${mb}MB engine=${ReciteEngine.state.value}")
        }
    }

    fun stop() { stopping = true }

    override fun onCleared() { stopping = true }

    fun recite() = run(live = true) { send -> microphone(send) }

    /** Pushes the clip as fast as the engine takes it. */
    fun playClip() = run(live = false) { send ->
        val bytes = clip.readBytes()
        val pcm = ByteBuffer.wrap(bytes, WAV_HEADER, bytes.size - WAV_HEADER).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        while (pcm.hasRemaining() && !stopping) {
            val n = minOf(CHUNK, pcm.remaining())
            send(FloatArray(n) { pcm.get() / 32768f })
        }
    }

    /** [live]: the sound comes as it is recited, so what waits for the engine is counted. */
    private fun run(live: Boolean, source: suspend (send: suspend (FloatArray) -> Unit) -> Unit) {
        val passage = passage() ?: return
        if (take?.isActive == true) return
        stopping = false
        _state.update { it.copy(read = emptySet(), review = emptyMap(), cost = null, error = null, listening = true) }
        take = viewModelScope.launch {
            try {
                val session = ReciteEngine.start(getApplication(), passage)
                try {
                    // A scope of its own, so a microphone that fails is an error shown below, not a crash.
                    coroutineScope {
                        val queue = Channel<FloatArray>(Channel.UNLIMITED)
                        val sent = AtomicLong()
                        var taken = 0L
                        val reader = launch(Dispatchers.IO) {
                            try {
                                source { sent.addAndGet(it.size.toLong()); queue.send(it) }
                            } finally {
                                queue.close()
                            }
                        }
                        var cost = TakeCost()
                        for (pcm in queue) {
                            val t = SystemClock.elapsedRealtime()
                            val events = session.pushAudio(pcm, RATE)
                            val ms = SystemClock.elapsedRealtime() - t
                            taken += pcm.size
                            cost = TakeCost(
                                audioMs = taken * 1000 / RATE,
                                workMs = cost.workMs + ms,
                                behindMs = if (live) maxOf(cost.behindMs, (sent.get() - taken) * 1000 / RATE) else 0,
                                slowestMs = maxOf(cost.slowestMs, ms),
                            )
                            show(events, cost)
                        }
                        reader.join()
                        show(session.end(), cost)
                        Log.i(TAG, "take $passage cost=$cost perSecond=${cost.perSecondMs}ms read=${_state.value.words.count { !it.isEnd && Triple(it.surah, it.ayah, it.position) in _state.value.read }}/${_state.value.words.count { !it.isEnd }} review=${_state.value.review.values}")
                    }
                } finally {
                    withContext(NonCancellable) { session.dispose() }
                }
            } catch (e: Exception) {
                if (!isActive) throw e
                Log.w(TAG, "take failed", e)
                _state.update { it.copy(error = e.message) }
            } finally {
                _state.update { it.copy(listening = false) }
                measureMemory()
            }
        }
    }

    @SuppressLint("MissingPermission") // The screen asks before it starts.
    private suspend fun microphone(send: suspend (FloatArray) -> Unit) {
        val least = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(least, RATE)
        )
        try {
            check(record.state == AudioRecord.STATE_INITIALIZED) { "Could not open the microphone" }
            record.startRecording()
            val pcm = ShortArray(CHUNK)
            while (!stopping) {
                val n = record.read(pcm, 0, pcm.size)
                if (n < 0) break
                send(FloatArray(n) { pcm[it] / 32768f })
            }
            record.stop()
        } finally {
            record.release()
        }
    }

    private fun show(events: List<TilawaEvent>, cost: TakeCost) = _state.update { s ->
        var read = s.read
        var review = s.review
        for (e in events) when (e) {
            is TilawaEvent.Position -> {
                read = read - e.withdrawn.map(::key).toSet()
                val at = e.observed.firstOrNull()
                if (e.state == "locked" && at != null) read = read + between(s.words, key(at.spanStart), key(at.spanEnd))
            }
            is TilawaEvent.Checker ->
                review = if (e.state == "confirmed" || e.due) review + (e.id to (key(e.location) to e.errorClass))
                else if (e.state != "suspected") review - e.id
                else review
            else -> Unit
        }
        s.copy(read = read, review = review, cost = cost)
    }

    private fun key(w: WordRef) = Triple(w.surah, w.ayah, ReciteEngine.wordPosition(w))

    private fun between(words: List<QuranWord>, first: Triple<Int, Int, Int>, last: Triple<Int, Int, Int>) = words
        .map { Triple(it.surah, it.ayah, it.position) }
        .filter { compareValuesBy(it, first, { k -> k.second }, { k -> k.third }) >= 0 && compareValuesBy(it, last, { k -> k.second }, { k -> k.third }) <= 0 }

    private companion object {
        const val TAG = "ReciteTrial"
        const val WAV_HEADER = 44
    }
}

/** Debug builds only. It has an icon of its own in the launcher. */
class ReciteTrialActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MutqanTheme(themeKey = ThemeKey.LIGHT, palette = Palette.fromString(null)) {
                val arabic = LocalConfiguration.current.locales[0].language == "ar"
                MaterialTheme(MaterialTheme.colorScheme, MaterialTheme.shapes, folioTypography(arabic)) { ReciteTrialScreen(arabic) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReciteTrialScreen(arabic: Boolean, model: ReciteTrialViewModel = viewModel()) {
    fun t(ar: String, en: String) = if (arabic) ar else en
    val context = LocalContext.current
    val s by model.state.collectAsState()
    val engine by ReciteEngine.state.collectAsState()
    val view = LocalView.current
    var hasClip by remember { mutableStateOf(false) }
    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { if (it) model.recite() }

    KeepReciteEngineReady()
    LifecycleStartEffect(Unit) { onStopOrDispose { model.stop() } }
    LaunchedEffect(engine) {
        hasClip = model.clip.exists()
        if (engine is ReciteEngine.State.Ready || engine is ReciteEngine.State.Off) model.measureMemory()
    }
    LaunchedEffect(s.listening) { view.keepScreenOn = s.listening }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(t("تجربة التسميع", "Recitation trial"), style = MaterialTheme.typography.headlineSmall)

        val mb = (ReciteEngine.DOWNLOAD_BYTES / 1_000_000.0).roundToInt()
        if (!ReciteEngine.isSupported) Text(t("يحتاج المستمع إلى هاتف 64 بت", "The listener needs a 64-bit phone"))
        else when (val e = engine) {
            is ReciteEngine.State.Off -> {
                val here = remember(e) { ReciteEngine.isDownloaded(context) }
                Text(if (here) t("المستمع غير محمَّل في الذاكرة", "Listener not loaded") else t("ملفات المستمع لم تُنزَّل بعد", "Listener not downloaded yet"))
                PrimaryButton(if (here) t("حضِّر", "Prepare") else t("نزِّل ($mb م.ب)", "Download ($mb MB)"), onClick = { ReciteEngine.prepare(context) })
            }
            is ReciteEngine.State.Preparing -> Text(
                if (e.totalBytes > 0 && e.doneBytes < e.totalBytes) t("يُنزَّل: ${e.doneBytes / 1_000_000} من $mb م.ب", "Downloading: ${e.doneBytes / 1_000_000} of $mb MB")
                else t("يُحضَّر…", "Getting ready…")
            )
            is ReciteEngine.State.Ready -> {
                Text(t("جاهز. استغرق ${e.tookMs / 1000.0} ث", "Ready. Took ${e.tookMs / 1000.0} s"))
                TonalButton(t("أفرغه من الذاكرة", "Unload"), onClick = { ReciteEngine.close() }, enabled = !s.listening)
            }
            is ReciteEngine.State.Failed -> {
                Text(e.message, color = MaterialTheme.colorScheme.error)
                PrimaryButton(t("أعد المحاولة", "Try again"), onClick = { ReciteEngine.prepare(context) })
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val field = Modifier.weight(1f)
            val digits = KeyboardOptions(keyboardType = KeyboardType.Number)
            OutlinedTextField(s.surah, { model.edit(surah = it) }, field, enabled = !s.listening, label = { Text(t("السورة", "Surah")) }, singleLine = true, keyboardOptions = digits)
            OutlinedTextField(s.from, { model.edit(from = it) }, field, enabled = !s.listening, label = { Text(t("من آية", "From")) }, singleLine = true, keyboardOptions = digits)
            OutlinedTextField(s.to, { model.edit(to = it) }, field, enabled = !s.listening, label = { Text(t("إلى آية", "To")) }, singleLine = true, keyboardOptions = digits)
        }

        if (s.listening) {
            PrimaryButton(t("توقف", "Stop"), onClick = model::stop, modifier = Modifier.fillMaxWidth())
        } else {
            val ready = engine is ReciteEngine.State.Ready && s.words.isNotEmpty()
            PrimaryButton(t("ابدأ التلاوة", "Start reciting"), enabled = ready, modifier = Modifier.fillMaxWidth(), onClick = {
                if (context.hasMicrophone()) model.recite() else askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
            })
            if (hasClip) TonalButton(t("جرِّب بالتسجيل", "Run the clip"), enabled = ready, modifier = Modifier.fillMaxWidth(), onClick = model::playClip)
        }
        s.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

        val review = s.review.values.associate { it }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (w in s.words) {
                val key = Triple(w.surah, w.ayah, w.position)
                val again = key in review
                Text(
                    w.hafs,
                    fontSize = 24.sp,
                    color = when {
                        again -> MaterialTheme.colorScheme.error
                        w.isEnd || key in s.read -> MaterialTheme.colorScheme.onBackground
                        else -> MaterialTheme.colorScheme.onBackground.copy(alpha = 0.25f)
                    },
                    textDecoration = if (again) TextDecoration.Underline else null
                )
            }
        }

        s.cost?.let { c ->
            Text(t("ثانية التلاوة تحتاج ${c.perSecondMs} مللي ثانية", "One second of recitation takes ${c.perSecondMs} ms"))
            Text(t("أكثر تأخر: ${c.behindMs} مللي ثانية، أبطأ خطوة: ${c.slowestMs}", "Most behind: ${c.behindMs} ms, slowest step: ${c.slowestMs} ms"))
        }
        if (s.review.isNotEmpty()) {
            Text(t("راجع هذه الكلمات", "Review these words"), style = MaterialTheme.typography.titleMedium)
            for ((key, kind) in s.review.values) {
                val word = s.words.firstOrNull { it.ayah == key.second && it.position == key.third }?.hafs.orEmpty()
                Text("$word (${key.second}:${key.third}) $kind")
            }
        }
        if (s.memoryMb > 0) Text(t("ذاكرة التطبيق الآن: ${s.memoryMb} م.ب", "App memory now: ${s.memoryMb} MB"))
    }
}

private fun Context.hasMicrophone() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
