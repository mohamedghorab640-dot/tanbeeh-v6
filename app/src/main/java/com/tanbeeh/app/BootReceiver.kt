package com.tanbeeh.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Alarms do not survive a reboot, so after BOOT_COMPLETED (and after the
 * app is updated) every not-done, future reminder is re-scheduled
 * from the tasks stored in TaskStore.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) return
        try {
            AlarmScheduler.scheduleAll(context)
        } catch (_: Exception) {
        }
    }
}
