package com.example.mutqan.domain.recite

import android.content.Context
import android.util.JsonReader
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

/**
 * The listener's files: its two models and the sounds of every verse, about 42 MB, downloaded once and only when the user
 * asks for the feature. They are put where the engine looks for its files, under the names it gives them, so it never
 * downloads anything itself.
 */
object ReciteFiles {

    /** [key]: where the engine looks for it. [name]: what it is called in our release. [origin]: where Tilawa keeps it. */
    private class Part(val key: String, val name: String, val origin: String, val bytes: Long, val sha256: String)

    private const val REFERENCE = "reference/ref-v6-45.json"

    // As Tilawa 3.0.0 lists them (its models-v6.json); another version of the library may want other files.
    private val PARTS = listOf(
        Part(
            "tilawa-v6-lite-int8@2/model.onnx", "tilawa-v6-lite-int8-2.onnx", "models/tilawa-v6-lite-int8/2/model.onnx",
            25_730_001, "fa3afec750979740f4477cee9837f9fbe07290eea239e11743baddb06f19d8a0"
        ),
        Part(
            "tilawa-v6-verifier-int8@2/verifier.onnx", "tilawa-v6-verifier-int8-2.onnx",
            "models/tilawa-v6-verifier-int8/2/verifier.onnx",
            13_692_713, "292b3eb01361e3d6c43b4ab07f68770026708e74abd0f9b0a91fc95057299a2a"
        ),
        Part(
            REFERENCE, "ref-v6-45.json", REFERENCE,
            2_274_422, "09d628ac59dde4dd5f2c6cb159a3019f1ac95761c012d2eea347991aadc8ee08"
        )
    )
    private const val OURS = "https://github.com/abdallacodes/Mutqan/releases/download/recite-tilawa-v6/"
    private const val THEIRS = "https://tilawa.dev/v6/"

    val totalBytes: Long = PARTS.sumOf { it.bytes }

    private val http by lazy { OkHttpClient() }

    private fun folder(context: Context) = File(context.noBackupFilesDir, "tilawa")

    fun areHere(context: Context): Boolean = PARTS.all { File(folder(context), it.key).length() == it.bytes }

    /** Fetches what is missing. [onProgress] is given the bytes here so far, on a background thread. */
    suspend fun download(context: Context, onProgress: (Long) -> Unit) = withContext(Dispatchers.IO) {
        var before = 0L
        for (part in PARTS) {
            val target = File(folder(context), part.key)
            if (target.length() != part.bytes) fetch(part, target) { onProgress(before + it) }
            before += part.bytes
            onProgress(before)
        }
    }

    fun delete(context: Context) {
        folder(context).deleteRecursively()
    }

    /**
     * The words of the Quran as the listener writes their sounds, each once, with the ids of the places where it stands. None
     * when they cannot be read. It takes a moment: not for the main thread.
     */
    fun words(context: Context, ids: WordIds): List<SpokenWord> = try {
        val sounds = ArrayList<String>()
        val places = ArrayList<Pair<Int, Int>>()
        JsonReader(File(folder(context), REFERENCE).bufferedReader()).use { json ->
            json.beginObject()
            while (json.hasNext()) when (json.nextName()) {
                // The word, its sounds, and more that is not needed here.
                "dict" -> json.eachArray { skipValue(); sounds += nextString() }
                // The surah, the verse, and which words of those it has.
                "packedAyahs" -> json.eachArray {
                    val surah = nextInt()
                    val ayah = nextInt()
                    var word = 0
                    beginArray()
                    while (hasNext()) places += nextInt() to ids.of(WordAt(surah, ayah, ++word))
                    endArray()
                }
                else -> json.skipValue()
            }
        }
        val at = places.groupBy({ it.first }, { it.second })
        sounds.mapIndexedNotNull { i, s -> at[i]?.let { SpokenWord(s, it) } }
    } catch (e: Exception) {
        Log.w("ReciteFiles", "the words' sounds could not be read", e)
        emptyList()
    }

    /** Reads the beginning of every array in the array that comes, and passes over the rest of it. */
    private inline fun JsonReader.eachArray(read: JsonReader.() -> Unit) {
        beginArray()
        while (hasNext()) {
            beginArray()
            read()
            while (hasNext()) skipValue()
            endArray()
        }
        endArray()
    }

    private suspend fun fetch(part: Part, target: File, onProgress: (Long) -> Unit) {
        target.parentFile?.mkdirs()
        val incoming = File(target.path + ".part")
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            open(part).use { response ->
                val body = response.body ?: throw IOException("Empty answer for ${part.name}")
                body.byteStream().use { input ->
                    incoming.outputStream().use { output ->
                        val buffer = ByteArray(1 shl 16)
                        var done = 0L
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            done += n
                            if (done > part.bytes) break
                            digest.update(buffer, 0, n)
                            output.write(buffer, 0, n)
                            onProgress(done)
                        }
                    }
                }
            }
            val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
            if (sha256 != part.sha256) throw IOException("${part.name} did not arrive whole")
            target.delete()
            if (!incoming.renameTo(target)) throw IOException("Could not keep ${part.name}")
        } finally {
            incoming.delete()
        }
    }

    /** From our own release, or from Tilawa's site when ours does not have it. */
    private fun open(part: Part): okhttp3.Response {
        val ours = http.newCall(Request.Builder().url(OURS + part.name).build()).execute()
        if (ours.isSuccessful) return ours
        ours.close()
        val theirs = http.newCall(Request.Builder().url(THEIRS + part.origin).build()).execute()
        if (theirs.isSuccessful) return theirs
        theirs.close()
        throw IOException("HTTP ${theirs.code} for ${part.name}")
    }
}
