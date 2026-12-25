package com.example.mutqan.ui.recite

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.mutqan.domain.recite.ReciteSound
import java.io.File

/**
 * Debug builds only: the covered page listens to a recording in place of the microphone, for trying it where there is no one
 * to recite. The app must be running, and the clip (16 kHz, mono, 16-bit WAV) in its own files:
 *
 *     adb shell am broadcast -n <app id>/com.example.mutqan.ui.recite.ReciteClipReceiver --es clip clip.wav
 *
 * Without the clip's name the microphone is used again.
 */
class ReciteClipReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        ReciteSound.recording = intent.getStringExtra("clip")?.let { File(context.filesDir, File(it).name) }?.takeIf { it.isFile }
        resultData = ReciteSound.recording?.path ?: "microphone"
    }
}
