package com.tanbeeh.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlin.math.abs

/**
 * Schedules / cancels exact native alarms for the tasks stored in TaskStore.
 *
 * Uses AlarmManager.setAlarmClock() — the most reliable API for an alarm
 * that must fire at an exact minute, wake the device from Doze / sleep,
 * and show a full-screen alarm UI over the lock screen.
 *
 * For each task (not done) three kinds of alarm can exist, each with its
 * own PendingIntent request code derived from "<taskId>|<kind>":
 * - "main"   : at task.at
 * - "pre"    : at task.at - preMin minutes (only if preMin > 0 and !preFired)
 * - "snooze" : at task.snoozeUntil (set by the 10-minute snooze button)
 * - "repeat" : for repeating tasks, at lastFiredAt + repeatMin minutes
 *              (after the first fire, AlarmReceiver updates lastFiredAt
 *              and scheduleAll() sets up the next one)
 *
 * Requires SCHEDULE_EXACT_ALARM (Android 12+). Without it scheduling is
 * skipped instead of crashing; setupPermissions() in MainActivity guides
 * the user to grant it.
 */
object AlarmScheduler {

    const val ACTION_ALARM = "com.tanbeeh.app.ALARM"
    const val EXTRA_TASK_ID = "task_id"
    const val EXTRA_TITLE = "title"
    const val EXTRA_AT = "at"
    const val EXTRA_IS_PRE = "is_pre"
    const val EXTRA_PRE_MIN = "pre_min"
    const val EXTRA_IS_SNOOZE = "is_snooze"

    private const val KIND_MAIN = "main"
    private const val KIND_PRE = "pre"
    private const val KIND_SNOOZE = "snooze"
    private const val KIND_REPEAT = "repeat"

    fun canScheduleExact(context: Context): Boolean {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.canScheduleExactAlarms()
        } else {
            true
        }
    }

    private fun requestCode(taskId: String, kind: String): Int {
        val h = (taskId + "|" + kind).hashCode()
        return if (h == Int.MIN_VALUE) 0 else abs(h)
    }

    private fun key(taskId: String, kind: String) = "$taskId|$kind"

    private fun alarmIntent(
        context: Context,
        task: TanbeehTask,
        kind: String,
        isPre: Boolean,
        isSnooze: Boolean
    ): Intent {
        return Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_ALARM
            putExtra(EXTRA_TASK_ID, task.id)
            putExtra(EXTRA_TITLE, task.title)
            putExtra(EXTRA_AT, task.at)
            putExtra(EXTRA_IS_PRE, isPre)
            putExtra(EXTRA_PRE_MIN, task.preMin)
            putExtra(EXTRA_IS_SNOOZE, isSnooze)
        }
    }

    private fun pendingIntent(
        context: Context,
        task: TanbeehTask,
        kind: String,
        isPre: Boolean,
        isSnooze: Boolean
    ): PendingIntent {
        return PendingIntent.getBroadcast(
            context,
            requestCode(task.id, kind),
            alarmIntent(context, task, kind, isPre, isSnooze),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun scheduleOne(
        context: Context,
        task: TanbeehTask,
        kind: String,
        triggerAt: Long,
        isPre: Boolean,
        isSnooze: Boolean
    ): Boolean {
        if (!canScheduleExact(context)) return false
        if (triggerAt <= System.currentTimeMillis()) return false
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val showIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val pi = pendingIntent(context, task, kind, isPre, isSnooze)
        val info = AlarmManager.AlarmClockInfo(triggerAt, showIntent)
        am.setAlarmClock(info, pi)
        return true
    }

    private fun cancelOne(context: Context, taskId: String, kind: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            action = ACTION_ALARM
        }
        val pi = PendingIntent.getBroadcast(
            context,
            requestCode(taskId, kind),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        am.cancel(pi)
        pi.cancel()
    }

    /** Cancel every alarm we scheduled before, then schedule the current tasks. */
    fun scheduleAll(context: Context) {
        val tasks = TaskStore.loadTasks(context)
        val now = System.currentTimeMillis()
        val wanted = mutableSetOf<String>()

        for (task in tasks) {
            if (task.done) continue

            // Snoozed: ring again at snoozeUntil, nothing else until then.
            if (task.snoozeUntil > now) {
                if (scheduleOne(context, task, KIND_SNOOZE, task.snoozeUntil, false, true)) {
                    wanted.add(key(task.id, KIND_SNOOZE))
                }
                continue
            }

            if (task.at > now) {
                if (scheduleOne(context, task, KIND_MAIN, task.at, false, false)) {
                    wanted.add(key(task.id, KIND_MAIN))
                }
                if (task.preMin > 0 && !task.preFired) {
                    val preAt = task.at - task.preMin * 60_000L
                    if (preAt > now &&
                        scheduleOne(context, task, KIND_PRE, preAt, true, false)
                    ) {
                        wanted.add(key(task.id, KIND_PRE))
                    }
                }
            } else {
                // Overdue: only repeating tasks get a next alarm.
                // (One-shot overdue tasks are handled by the web UI when
                //  the app is opened, exactly like the original app.)
                if (task.repeatMin > 0 && task.lastFiredAt > 0) {
                    var next = task.lastFiredAt + task.repeatMin * 60_000L
                    if (next <= now) next = now + task.repeatMin * 60_000L
                    if (scheduleOne(context, task, KIND_REPEAT, next, false, false)) {
                        wanted.add(key(task.id, KIND_REPEAT))
                    }
                }
            }
        }

        // Cancel alarms for tasks that are done / deleted / no longer due.
        val previous = TaskStore.loadScheduledKeys(context)
        for (oldKey in previous - wanted) {
            val sep = oldKey.lastIndexOf('|')
            if (sep > 0) {
                cancelOne(context, oldKey.substring(0, sep), oldKey.substring(sep + 1))
            }
        }
        TaskStore.saveScheduledKeys(context, wanted)
    }

    /** Cancel every alarm for one task (used when it is marked done). */
    fun cancelTask(context: Context, taskId: String) {
        for (kind in listOf(KIND_MAIN, KIND_PRE, KIND_SNOOZE, KIND_REPEAT)) {
            cancelOne(context, taskId, kind)
        }
    }
}
