package com.tanbeeh.app

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat

/**
 * Foreground service that keeps ringing + speaking while the alarm screen
 * is shown. Android kills background work aggressively, so the sound and
 * the native Arabic TTS live here (foreground, with a notification)
 * instead of in the receiver — this is what makes the alarm speak the
 * task name even when the app is closed and the phone is locked.
 *
 * Actions (sent by AlarmActivity buttons):
 * - ACTION_STOP: stop tone + TTS and stop the service.
 * - ACTION_SPEAK_AGAIN: speak the task name again.
 */
class AlarmService : Service() {

    companion object {
        const val ACTION_STOP = "com.tanbeeh.app.ACTION_STOP"
        const val ACTION_SPEAK_AGAIN = "com.tanbeeh.app.ACTION_SPEAK_AGAIN"
        private const val SPEAK_REPEAT_MS = 10_000L
        private const val FIRST_SPEAK_DELAY_MS = 1_200L
    }

    private val handler = Handler(Looper.getMainLooper())
    private var tts: TtsHelper? = null
    private var currentPhrase: String = ""
    private var currentTitle: String = ""

    private val speakRunnable = object : Runnable {
        override fun run() {
            if (currentPhrase.isNotBlank()) {
                tts?.speak(currentPhrase)
            }
            handler.postDelayed(this, SPEAK_REPEAT_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopRinging()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SPEAK_AGAIN -> {
                if (currentPhrase.isNotBlank()) tts?.speak(currentPhrase)
                return START_STICKY
            }
        }

        val title = intent?.getStringExtra(AlarmScheduler.EXTRA_TITLE) ?: ""
        if (title.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val taskId = intent?.getStringExtra(AlarmScheduler.EXTRA_TASK_ID) ?: ""
val at = intent?.getLongExtra(AlarmScheduler.EXTRA_AT, 0L) ?: 0L
val isPre = intent?.getBooleanExtra(AlarmScheduler.EXTRA_IS_PRE, false) ?: false
val preMin = intent?.getIntExtra(AlarmScheduler.EXTRA_PRE_MIN, 0) ?: 0, 0)

        currentTitle = title
        currentPhrase = TtsHelper.phraseFor(title, isPre, preMin)

        val alarmIntent = Intent(this, AlarmActivity::class.java).apply {
            putExtra(AlarmScheduler.EXTRA_TASK_ID, taskId)
            putExtra(AlarmScheduler.EXTRA_TITLE, title)
            putExtra(AlarmScheduler.EXTRA_AT, at)
            putExtra(AlarmScheduler.EXTRA_IS_PRE, isPre)
            putExtra(AlarmScheduler.EXTRA_PRE_MIN, preMin)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val contentPending = PendingIntent.getActivity(
            this,
            0,
            alarmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        AlarmReceiver.createChannel(this)
        val notification = ringingNotification(contentPending)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                1,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(1, notification)
        }

        // Tone in a loop + native Arabic TTS, repeated every 10 seconds.
        TonePlayer.start(this)
        tts = TtsHelper(this)
        handler.removeCallbacks(speakRunnable)
        handler.postDelayed(speakRunnable, FIRST_SPEAK_DELAY_MS)

        return START_STICKY
    }

    private fun ringingNotification(contentPending: PendingIntent): Notification {
        return NotificationCompat.Builder(this, AlarmReceiver.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("المنبه بيرن")
            .setContentText(currentTitle.ifBlank { "حان وقت التذكير" })
            .setContentIntent(contentPending)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setOngoing(true)
            .build()
    }

    private fun stopRinging() {
        handler.removeCallbacks(speakRunnable)
        TonePlayer.stop()
        tts?.stop()
        tts?.shutdown()
        tts = null
        currentPhrase = ""
        currentTitle = ""
    }

    override fun onDestroy() {
        stopRinging()
        super.onDestroy()
    }
}
