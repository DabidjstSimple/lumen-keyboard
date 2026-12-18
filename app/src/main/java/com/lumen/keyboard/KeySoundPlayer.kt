package com.lumen.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool

/** Which recorded click to play. */
enum class ClickKind { LETTER, SPACE, SPECIAL }

/**
 * Plays the bundled iPhone keyboard recordings.
 *
 * Design notes (earlier versions were silent on some devices):
 *  - USAGE_MEDIA follows media volume, which people actually have turned up.
 *    USAGE_ASSISTANCE_SONIFICATION follows the notification/system volume, which is muted
 *    on many phones and by Do Not Disturb, and made every key click silent.
 *  - Playback is NOT gated on an async "loaded" callback. Some devices never fire that
 *    callback, so a gate there blocks sound permanently. We call play() every time and
 *    only fall back if it genuinely fails.
 *  - If SoundPool cannot play, a cached MediaPlayer plays the same WAV as a second path.
 *    AudioManager.playSoundEffect is deliberately not used: it is silent unless the
 *    system "touch sounds" setting is enabled.
 */
class KeySoundPlayer(private val context: Context) {

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(12)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val resIds = intArrayOf(R.raw.key_letter, R.raw.key_space, R.raw.key_special)
    private val soundIds = IntArray(3)

    // Secondary path: one MediaPlayer per sample, prepared up front and rewound on each play.
    private val fallbackPlayers = arrayOfNulls<MediaPlayer>(3)

    init {
        for (i in resIds.indices) {
            soundIds[i] = soundPool.load(context, resIds[i], 1)
            fallbackPlayers[i] = runCatching { MediaPlayer.create(context, resIds[i]) }.getOrNull()
        }
    }

    fun play(kind: ClickKind, volume: Float = 0.95f) {
        val i = when (kind) {
            ClickKind.LETTER -> 0
            ClickKind.SPACE -> 1
            ClickKind.SPECIAL -> 2
        }
        val jitter = ((System.nanoTime() ushr 9) and 3L).toInt()
        val rate = 0.985f + jitter * 0.006f
        val v = (volume - jitter * 0.012f).coerceIn(0.1f, 1f)

        // Primary path. Do not gate on a load callback — try every time.
        val played = soundPool.play(soundIds[i], v, v, 1, 0, rate) > 0
        if (played) return

        // Secondary path via MediaPlayer.
        var mp = fallbackPlayers[i]
        if (mp == null) {
            mp = runCatching { MediaPlayer.create(context, resIds[i]) }.getOrNull()
            fallbackPlayers[i] = mp
        }
        mp?.let {
            runCatching {
                it.seekTo(0)
                it.setVolume(v, v)
                it.start()
            }
        }
    }

    fun release() {
        soundPool.release()
        fallbackPlayers.forEach { runCatching { it?.release() } }
        fallbackPlayers.fill(null)
    }
}
