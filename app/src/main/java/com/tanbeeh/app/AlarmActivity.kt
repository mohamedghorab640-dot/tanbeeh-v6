package com.tanbeeh.app

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Full-screen alarm screen.
 *
 * The manifest sets showWhenLocked + turnScreenOn, and onCreate adds
 * FLAG_KEEP_SCREEN_ON, so this screen appears over the lock screen and
 * wakes the device. It shows the task name big, with three actions:
 * خلصتها (done), غفوة 10 دقايق (snooze 10 min), انطق الاسم تاني (speak again).
 *
 * Done / snooze update the task in TaskStore (the same JSON the web UI
 * uses), so when MainActivity resumes, nativeRefresh() in index.html
 * picks the change up via getTasks(). The back button is disabled so
 * the user must choose one of the three actions.
 */
class AlarmActivity : Activity() {

    private var taskId: String = ""
    private var title: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }

        taskId = intent.getStringExtra(AlarmScheduler.EXTRA_TASK_ID) ?: ""
        title = intent.getStringExtra(AlarmScheduler.EXTRA_TITLE) ?: ""
        val at = intent.getLongExtra(AlarmScheduler.EXTRA_AT, 0L)
        val isPre = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_PRE, false)
        val preMin = intent.getIntExtra(AlarmScheduler.EXTRA_PRE_MIN, 0)
        if (title.isBlank()) title = "حان وقت التذكير"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
            setBackgroundColor(Color.WHITE)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val header = TextView(this).apply {
            text = "⏰ المنبه"
            textSize = 28f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
        }
        root.addView(header)

        val timeText = TextView(this).apply {
            text = SimpleDateFormat("hh:mm a", Locale("ar")).format(Date())
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(Color.DKGRAY)
        }
        root.addView(timeText)

        val tagText = TextView(this).apply {
            text = if (isPre) "⏳ تذكير مبكر — باقي $preMin دقائق" else "⏰ حان الميعاد الآن بالظبط!"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(Color.DKGRAY)
        }
        root.addView(tagText)

        val titleText = TextView(this).apply {
            text = title
            textSize = 34f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 48, 0, 8)
        }
        root.addView(titleText)

        if (at > 0L) {
            val subText = TextView(this).apply {
                text = SimpleDateFormat("yyyy/MM/dd hh:mm a", Locale("ar")).format(Date(at))
                textSize = 16f
                gravity = Gravity.CENTER
                setTextColor(Color.DKGRAY)
                setPadding(0, 0, 0, 48)
            }
            root.addView(subText)
        }

        val doneBtn = Button(this).apply {
            text = "خلصتها"
            textSize = 20f
            setOnClickListener { onDoneClicked() }
        }
        root.addView(doneBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 24 })

        val snoozeBtn = Button(this).apply {
            text = "غفوة 10 دقايق"
            textSize = 20f
            setOnClickListener { onSnoozeClicked() }
        }
        root.addView(snoozeBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 24 })

        val speakBtn = Button(this).apply {
            text = "انطق الاسم تاني"
            textSize = 20f
            setOnClickListener { onSpeakAgainClicked() }
        }
        root.addView(speakBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 24 })

        setContentView(root)
    }

    // No dismissing the alarm with the back button — choose an action.
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
    }

    private fun stopServiceAndFinish() {
        val stop = Intent(this, AlarmService::class.java).apply {
            action = AlarmService.ACTION_STOP
        }
        startService(stop)
        finish()
    }

    private fun onDoneClicked() {
        if (taskId.isNotBlank()) {
            TaskStore.updateTask(this, taskId) { it.copy(done = true) }
            AlarmScheduler.cancelTask(this, taskId)
            AlarmScheduler.scheduleAll(this)
        }
        stopServiceAndFinish()
    }

    private fun onSnoozeClicked() {
        if (taskId.isNotBlank()) {
            val until = System.currentTimeMillis() + 10 * 60_000L
            TaskStore.updateTask(this, taskId) { it.copy(snoozeUntil = until) }
            AlarmScheduler.scheduleAll(this)
        }
        stopServiceAndFinish()
    }

    private fun onSpeakAgainClicked() {
        val again = Intent(this, AlarmService::class.java).apply {
            action = AlarmService.ACTION_SPEAK_AGAIN
        }
        startService(again)
    }
}
