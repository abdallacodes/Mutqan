package com.example.mutqan.domain.recite

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * The buzz at a place to look at again. The reader looks away from the phone, so it is the phone's only word to them and not
 * the light touch of a pressed button: those are often turned off in the phone's settings (and so was every other kind there
 * on the owner's phone, but for calls), which left this one silent too. It goes as the kind that tells something to a user
 * who is not looking, and the app's own switch turns it off.
 */
object ReciteBuzz {
    /** Two short pulses, apart from the one of a message; short, since the microphone is open. */
    private val PULSES = longArrayOf(0, 80, 90, 80)
    private val STRENGTH = intArrayOf(0, 255, 0, 255)

    fun buzz(context: Context) {
        val vibrator = vibrator(context)?.takeIf { it.hasVibrator() } ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(
                VibrationEffect.createWaveform(PULSES, STRENGTH, -1),
                VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ACCESSIBILITY)
            )
            return
        }
        val kind = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).build()
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(PULSES, STRENGTH, -1), kind)
        } else {
            vibrator.vibrate(PULSES, -1, kind)
        }
    }

    private fun vibrator(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
}
