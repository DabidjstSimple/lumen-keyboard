package com.lumen.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool

/**
 * Low-latency key click playback.
 *
 * The iOS style plays a short synthesized "tock" bundled in `res/raw`, so the
 * keyboard sounds the same on every device instead of inheriting the OEM click.
 * The system style keeps using [android.media.AudioManager]'s effect.
 */
class KeySoundPlayer(context: Context) {

    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(8)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .setFlags(AudioAttributes.FLAG_LOW_LATENCY)
                .build()
        )
        .build()

    private val loaded = BooleanArray(2)
    private var clickId = 0
    private var deleteId = 0

    init {
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                if (sampleId == clickId) loaded[0] = true
                if (sampleId == deleteId) loaded[1] = true
            }
        }
        clickId = pool.load(context, R.raw.ios_key_click, 1)
        deleteId = pool.load(context, R.raw.ios_key_delete, 1)
    }

    /** Plays one click. Safe to call on every touch-down, including fast rolls. */
    fun play(delete: Boolean, volume: Float = 0.62f) {
        val index = if (delete) 1 else 0
        if (!loaded[index]) return
        val id = if (delete) deleteId else clickId
        // Slight rate variation keeps rapid typing from sounding like a machine gun.
        val jitter = ((System.nanoTime() ushr 9) and 3L).toInt() * 0.006f
        val rate = if (delete) 0.94f else 0.99f + jitter
        pool.play(id, volume, volume, 1, 0, rate)
    }

    fun release() {
        pool.release()
    }
}
