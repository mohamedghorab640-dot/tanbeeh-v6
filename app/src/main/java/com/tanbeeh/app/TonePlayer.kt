package com.tanbeeh.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Alarm tone player.
 *
 * First choice: the tone the user picked with chooseTone() (saved URI),
 * or the system default alarm tone — played in a loop with MediaPlayer
 * on the alarm audio stream, like the original Tanbeeh app did.
 * Fallback: a code-generated classic bell (ToneGenerator), so the alarm
 * still rings even if the saved tone cannot be played.
 */
object TonePlayer {

    private var mediaPlayer: MediaPlayer? = null

    private fun toneUri(context: Context): Uri {
        val saved = TaskStore.loadToneUri(context)
        if (!saved.isNullOrBlank()) {
            try { return Uri.parse(saved) } catch (_: Exception) { }
        }
        return RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    }

    /** Start ringing in a loop (runs on its own thread; MediaPlayer.prepare blocks). */
    fun start(context: Context) {
        stop()
        Thread {
            try {
                val mp = MediaPlayer()
                mp.setDataSource(context, toneUri(context))
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                mp.isLooping = true
                mp.prepare()
                mediaPlayer = mp
                mp.start()
            } catch (_: Exception) {
                // MediaPlayer failed (bad URI, missing file...) — fall back to beeps.
                try { SoundHelper.play("classic") } catch (_: Exception) { }
            }
        }.also { it.isDaemon = true; it.start() }
    }

    /** Play the tone once, for the preview button. */
    fun playPreview(context: Context) {
        Thread {
            try {
                val mp = MediaPlayer()
                mp.setDataSource(context, toneUri(context))
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                mp.isLooping = false
                mp.setOnCompletionListener { try { it.release() } catch (_: Exception) { } }
                mp.prepare()
                mp.start()
            } catch (_: Exception) {
                try { SoundHelper.playPreview("classic") } catch (_: Exception) { }
            }
        }.also { it.isDaemon = true; it.start() }
    }

    fun stop() {
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (_: Exception) { }
        mediaPlayer = null
        try { SoundHelper.stop() } catch (_: Exception) { }
    }
}

/**
 * Code-generated alarm sounds (ToneGenerator, no audio files).
 * Used as a fallback when MediaPlayer cannot play the chosen tone,
 * and for the classic preview sound.
 */
object SoundHelper {

    private val playing = AtomicBoolean(false)
    private var worker: Thread? = null

    fun isPlaying(): Boolean = playing.get()

    fun play(soundKey: String) {
        stop()
        playing.set(true)
        worker = Thread {
            val gen = try {
                android.media.ToneGenerator(AudioManager.STREAM_ALARM, 100)
            } catch (_: Exception) {
                null
            } ?: return@Thread
            try {
                while (playing.get()) {
                    playOneCycle(gen, soundKey)
                }
            } finally {
                try { gen.release() } catch (_: Exception) { }
            }
        }.also { it.isDaemon = true; it.start() }
    }

    fun playPreview(soundKey: String) {
        Thread {
            val gen = try {
                android.media.ToneGenerator(AudioManager.STREAM_ALARM, 80)
            } catch (_: Exception) {
                null
            } ?: return@Thread
            try {
                playOneCycle(gen, soundKey)
            } finally {
                try { gen.release() } catch (_: Exception) { }
            }
        }.also { it.isDaemon = true; it.start() }
    }

    fun stop() {
        playing.set(false)
        worker?.interrupt()
        worker = null
    }

    private fun tone(gen: android.media.ToneGenerator, tone: Int, ms: Int) {
        try {
            gen.startTone(tone, ms)
            Thread.sleep(ms.toLong() + 60)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (_: Exception) {
        }
    }

    private fun pause(ms: Int) {
        try { Thread.sleep(ms.toLong()) } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun playOneCycle(gen: android.media.ToneGenerator, soundKey: String) {
        when (soundKey) {
            "digital" -> {
                repeat(4) { tone(gen, android.media.ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 150) }
                pause(250)
            }
            "calm" -> {
                tone(gen, android.media.ToneGenerator.TONE_CDMA_DIAL_TONE_LITE, 900)
                pause(600)
            }
            "strong" -> {
                tone(gen, android.media.ToneGenerator.TONE_CDMA_HIGH_L, 300)
                tone(gen, android.media.ToneGenerator.TONE_CDMA_LOW_L, 300)
                tone(gen, android.media.ToneGenerator.TONE_CDMA_HIGH_L, 300)
                pause(200)
            }
            else -> { // classic: two bell-like rings
                tone(gen, android.media.ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 600)
                pause(150)
                tone(gen, android.media.ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 600)
                pause(700)
            }
        }
    }
}
