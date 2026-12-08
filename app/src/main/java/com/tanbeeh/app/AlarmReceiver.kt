package com.tanbeeh.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import kotlin.math.abs

/**
 * Fired by AlarmManager at the exact trigger time, even in Doze / sleep.
 *
 * Three things happen here:
 * 1. A high-priority notification with a full-screen intent is posted.
 *    On a locked phone this is what wakes the screen and opens
 *    AlarmActivity over the lock screen.
 * 2. The fired task is updated in TaskStore (preFired / lastFiredAt /
 *    missedCount) and AlarmScheduler.scheduleAll() sets up the next
 *    alarm (main alarm after a pre-alarm, next repeat, ...).
 * 3. The foreground service is started, which actually plays the tone
 *    and speaks the task name with native TTS.
 */
class AlarmReceiver : BroadcastReceiver() {

    companion object {
        const val CHANNEL_ID = "tanbeeh_alarm_channel"

        fun createChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "المنبهات",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "قناة منبهات المهام والمواعيد"
                setBypassDnd(true)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(channel)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getStringExtra(AlarmScheduler.EXTRA_TASK_ID) ?: return
        val title = intent.getStringExtra(AlarmScheduler.EXTRA_TITLE) ?: ""
        if (title.isBlank()) return
        val at = intent.getLongExtra(AlarmScheduler.EXTRA_AT, 0L)
        val isPre = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_PRE, false)
        val preMin = intent.getIntExtra(AlarmScheduler.EXTRA_PRE_MIN, 0)
        val isSnooze = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_SNOOZE, false)
        val now = System.currentTimeMillis()

        // Record the fire so repeats / pre-alarms behave like the web UI:
        // pre -> preFired=true; main/snooze/repeat -> lastFiredAt=now, missedCount+1.
        TaskStore.updateTask(context, taskId) { t ->
            if (isPre) {
                t.copy(preFired = true)
            } else {
                t.copy(lastFiredAt = now, snoozeUntil = 0L, missedCount = t.missedCount + 1)
            }
        }
        AlarmScheduler.scheduleAll(context)

        createChannel(context)

        val alarmIntent = Intent(context, AlarmActivity::class.java).apply {
            putExtra(AlarmScheduler.EXTRA_TASK_ID, taskId)
            putExtra(AlarmScheduler.EXTRA_TITLE, title)
            putExtra(AlarmScheduler.EXTRA_AT, at)
            putExtra(AlarmScheduler.EXTRA_IS_PRE, isPre)
            putExtra(AlarmScheduler.EXTRA_PRE_MIN, preMin)
            putExtra(AlarmScheduler.EXTRA_IS_SNOOZE, isSnooze)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val notifId = abs((taskId + if (isPre) "|pre" else "|main").hashCode())
        val fullScreenPending = PendingIntent.getActivity(
            context,
            notifId,
            alarmIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(if (isPre) "تذكير مبكر" else "حان وقت التذكير")
            .setContentText(title)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(fullScreenPending, true)
            .setAutoCancel(true)
            .build()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(notifId, notification)

        // Start the foreground service that rings + speaks.
        val serviceIntent = Intent(context, AlarmService::class.java).apply {
            putExtra(AlarmScheduler.EXTRA_TASK_ID, taskId)
            putExtra(AlarmScheduler.EXTRA_TITLE, title)
            putExtra(AlarmScheduler.EXTRA_AT, at)
            putExtra(AlarmScheduler.EXTRA_IS_PRE, isPre)
            putExtra(AlarmScheduler.EXTRA_PRE_MIN, preMin)
            putExtra(AlarmScheduler.EXTRA_IS_SNOOZE, isSnooze)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(serviceIntent)
        } else {
            context.startService(serviceIntent)
        }
    }
}
