package com.tanbeeh.app

import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.core.app.ActivityCompat

/**
 * Main screen: a full-screen WebView showing the Tanbeeh web UI
 * (assets/index.html). All native behaviour lives behind the
 * "AndroidAlarm" JavaScript bridge, which the web UI already calls:
 * sync / getTasks / previewTone / setupPermissions / chooseTone,
 * plus the new speak() / stopSpeaking() that speak Arabic with the
 * NATIVE Android TextToSpeech engine — the WebView speechSynthesis
 * in the old app does not work on this phone.
 *
 * When the app is open, the web UI itself shows the ringing overlay
 * only when there is no native bridge; with the bridge present the
 * native AlarmActivity (fired by AlarmManager) is the alarm screen,
 * so the alarm also rings + speaks when the app is closed / locked.
 */
class MainActivity : Activity() {

    private lateinit var webView: WebView
    private var tts: TtsHelper? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    companion object {
        private const val REQ_TONE_PICKER = 1001
        private const val REQ_NOTIFICATIONS = 1002
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        webView = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            settings.allowFileAccessFromFileURLs = true
            settings.allowUniversalAccessFromFileURLs = true
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            addJavascriptInterface(Bridge(), "AndroidAlarm")
        }
        setContentView(webView)
        webView.loadUrl("file:///android_asset/index.html")

        // Re-schedule any tasks stored from a previous session / update.
        try { AlarmScheduler.scheduleAll(this) } catch (_: Exception) { }
    }

    private fun ttsHelper(): TtsHelper {
        if (tts == null) tts = TtsHelper(this)
        return tts!!
    }

    /** Bridge called from the web UI (runs on a WebView thread, not the UI thread). */
    inner class Bridge {

        /** Save tasks JSON and (re)schedule all native alarms. */
        @JavascriptInterface
        fun sync(tasksJson: String) {
            try {
                TaskStore.saveTasksJson(this@MainActivity, tasksJson)
                AlarmScheduler.scheduleAll(this@MainActivity)
            } catch (_: Exception) { }
        }

        /** Stored tasks JSON ("" if none) — the web UI re-reads it on resume. */
        @JavascriptInterface
        fun getTasks(): String {
            return try {
                TaskStore.loadTasksJson(this@MainActivity)
            } catch (_: Exception) {
                ""
            }
        }

        /** Play the chosen alarm tone once, for the preview button. */
        @JavascriptInterface
        fun previewTone() {
            mainHandler.post {
                try { TonePlayer.playPreview(this@MainActivity) } catch (_: Exception) { }
            }
        }

        /** Native Arabic TTS — speaks the given text immediately. */
        @JavascriptInterface
        fun speak(text: String) {
            val clean = TtsHelper.cleanForSpeech(text)
            if (clean.isBlank()) return
            mainHandler.post {
                try { ttsHelper().speak(clean) } catch (_: Exception) { }
            }
        }

        /** Stop any speech started from the WebView (JS stopRinging). */
        @JavascriptInterface
        fun stopSpeaking() {
            mainHandler.post {
                try { tts?.stop() } catch (_: Exception) { }
            }
        }

        /** Open the system ringtone picker for alarm tones. */
        @JavascriptInterface
        fun chooseTone() {
            runOnUiThread {
                try {
                    val current = TaskStore.loadToneUri(this@MainActivity)
                    val picker = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                        putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "اختار صوت المنبه")
                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                        putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                        if (!current.isNullOrBlank()) {
                            try {
                                putExtra(
                                    RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                                    Uri.parse(current)
                                )
                            } catch (_: Exception) { }
                        }
                    }
                    startActivityForResult(picker, REQ_TONE_PICKER)
                } catch (_: Exception) {
                    Toast.makeText(
                        this@MainActivity,
                        "مش قادر افتح اختيار النغمة",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        /** Request the permissions the alarm needs, guiding via system screens. */
        @JavascriptInterface
        fun setupPermissions() {
            runOnUiThread {
                try {
                    // 1. Notifications (Android 13+).
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        ActivityCompat.requestPermissions(
                            this@MainActivity,
                            arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                            REQ_NOTIFICATIONS
                        )
                    }
                    // 2. Exact alarms (Android 12+).
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val am = getSystemService(ALARM_SERVICE) as android.app.AlarmManager
                        if (!am.canScheduleExactAlarms()) {
                            try {
                                startActivity(
                                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                        data = Uri.parse("package:$packageName")
                                    }
                                )
                            } catch (_: Exception) { }
                        }
                    }
                    // 3. Ignore battery optimisations (so alarms fire in Doze).
                    try {
                        val pm = getSystemService(POWER_SERVICE) as android.os.PowerManager
                        if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                            startActivity(
                                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                    data = Uri.parse("package:$packageName")
                                }
                            )
                        }
                    } catch (_: Exception) { }
                    // 4. Full-screen intent (Android 14+).
                    if (Build.VERSION.SDK_INT >= 34) {
                        try {
                            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
                            if (!nm.canUseFullScreenIntent()) {
                                startActivity(
                                    Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT).apply {
                                        data = Uri.parse("package:$packageName")
                                    }
                                )
                            }
                        } catch (_: Exception) { }
                    }
                } catch (_: Exception) {
                    Toast.makeText(
                        this@MainActivity,
                        "افتحي الأذونات من إعدادات التطبيق",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_TONE_PICKER && resultCode == RESULT_OK) {
            try {
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    data?.getParcelableExtra(
                        RingtoneManager.EXTRA_RINGTONE_PICKED_URI,
                        Uri::class.java
                    )
                } else {
                    @Suppress("DEPRECATION")
                    data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
                }
                // null URI = user picked "Silent": keep the default tone.
                if (uri != null) {
                    TaskStore.saveToneUri(this, uri.toString())
                    Toast.makeText(this, "تم اختيار صوت المنبه", Toast.LENGTH_SHORT).show()
                }
            } catch (_: Exception) { }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        try { TonePlayer.stop() } catch (_: Exception) { }
        try { tts?.shutdown() } catch (_: Exception) { }
        tts = null
        if (::webView.isInitialized) {
            try {
                webView.stopLoading()
                webView.destroy()
            } catch (_: Exception) { }
        }
        super.onDestroy()
    }
}
