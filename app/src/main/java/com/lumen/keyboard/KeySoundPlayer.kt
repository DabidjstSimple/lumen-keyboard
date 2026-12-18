package com.lumen.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool

/** Which recorded click to play. The three samples were cut from one iPhone keyboard
 *  recording and matched to the keys that produced them: the bright tick for letters,
 *  the deeper thock for the spacebar, and the softer click for the function keys. */
enum class ClickKind { LETTER, SPACE, SPECIAL }

/**
 * Low-latency key click playback using the bundled iPhone keyboard recordings.
 *
 * All three samples live in `res/raw` so the keyboard sounds the same on every device
 * instead of inheriting the OEM click.
 *
 * IMPORTANT: do not add [AudioAttributes.FLAG_LOW_LATENCY] here. Combined with
 * [AudioAttributes.USAGE_ASSISTANCE_SONIFICATION] it routes playback to an output that
 * is silent on a number of devices, which made every key click disappear. A plain
 * sonification configuration is audible everywhere. If a sample is not ready or fails
 * to play, we fall back to the system key click so a press is never completely silent.
 */
class KeySoundPlayer(context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(12)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val ids = intArrayOf(0, 0, 0)
    private val loaded = booleanArrayOf(false, false, false)

    init {
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                for (i in ids.indices) if (ids[i] == sampleId) loaded[i] = true
            }
        }
        ids[0] = pool.load(context, R.raw.key_letter, 1)
        ids[1] = pool.load(context, R.raw.key_space, 1)
        ids[2] = pool.load(context, R.raw.key_special, 1)
    }

    /**
     * Plays the click that matches the key. Safe to call on every touch-down, including
     * fast rolls. If the bundled sample is not ready or its playback fails, a system click
     * is played instead so the key always produces audible feedback.
     */
    fun play(kind: ClickKind, volume: Float = 0.90f) {
        val i = when (kind) {
            ClickKind.LETTER -> 0
            ClickKind.SPACE -> 1
            ClickKind.SPECIAL -> 2
        }
        // Slight rate and volume jitter keeps rapid typing from sounding like a machine gun.
        val jitter = ((System.nanoTime() ushr 9) and 3L).toInt()
        val rate = 0.985f + jitter * 0.006f
        val v = (volume - jitter * 0.012f).coerceIn(0.1f, 1f)

        val streamId = if (loaded[i]) pool.play(ids[i], v, v, 1, 0, rate) else 0
        if (streamId <= 0) {
            // Sample still loading, or playback was rejected — never leave a key silent.
            audioManager?.playSoundEffect(
                if (kind == ClickKind.SPECIAL) AudioManager.FX_KEYPRESS_DELETE else AudioManager.FX_KEY_CLICK,
                0.5f
            )
        }
    }

    fun release() {
        pool.release()
    }
}
