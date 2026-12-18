package com.lumen.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool

/** Which recorded click to play. The three samples were cut from one iPhone keyboard
 *  recording and matched to the keys that produced them: the bright tick for letters,
 *  the deeper thock for the spacebar, and the softer click for the function keys. */
enum class ClickKind { LETTER, SPACE, SPECIAL }

/**
 * Low-latency key click playback using the bundled iPhone keyboard recordings.
 *
 * All three samples live in `res/raw` so the keyboard sounds the same on every device
 * instead of inheriting the OEM click. The system style keeps using
 * [android.media.AudioManager]'s effect in [KeyboardService].
 */
class KeySoundPlayer(context: Context) {

    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(10)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .setFlags(AudioAttributes.FLAG_LOW_LATENCY)
                .build()
        )
        .build()

    private val ids = IntArray(3)
    private val loaded = BooleanArray(3)

    init {
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                for (i in ids.indices) if (sampleId == ids[i]) loaded[i] = true
            }
        }
        ids[0] = pool.load(context, R.raw.key_letter, 1)
        ids[1] = pool.load(context, R.raw.key_space, 1)
        ids[2] = pool.load(context, R.raw.key_special, 1)
    }

    /** Plays the click that matches the key. Safe to call on every touch-down, including fast rolls. */
    fun play(kind: ClickKind, volume: Float = 0.68f) {
        val i = when (kind) {
            ClickKind.LETTER -> 0
            ClickKind.SPACE -> 1
            ClickKind.SPECIAL -> 2
        }
        if (!loaded[i]) return
        // Slight rate and volume jitter keeps rapid typing from sounding like a machine gun.
        val jitter = ((System.nanoTime() ushr 9) and 3L).toInt()
        val rate = 0.985f + jitter * 0.006f
        val v = volume - jitter * 0.012f
        pool.play(ids[i], v, v, 1, 0, rate)
    }

    fun release() {
        pool.release()
    }
}
