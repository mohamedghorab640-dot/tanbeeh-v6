package com.tanbeeh.app

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Arabic Text-to-Speech helper (native android.speech.tts.TextToSpeech).
 * This is what makes the alarm speak even when the app is closed:
 * the WebView speechSynthesis in the old app does not work on this phone,
 * so all speaking goes through here.
 *
 * The engine is initialised lazily and shut down when the alarm ends,
 * so it never leaks across alarms. If TTS is not ready yet when speak()
 * is called, the text is queued and spoken as soon as onInit succeeds.
 */
class TtsHelper(context: Context) {

    private var tts: TextToSpeech? = null
    private var ready = false
    private var pendingText: String? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val eg = tts?.setLanguage(Locale("ar", "EG"))
                if (eg == TextToSpeech.LANG_MISSING_DATA ||
                    eg == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    val ar = tts?.setLanguage(Locale("ar"))
                    if (ar == TextToSpeech.LANG_MISSING_DATA ||
                        ar == TextToSpeech.LANG_NOT_SUPPORTED
                    ) {
                        tts?.setLanguage(Locale.getDefault())
                    }
                }
                tts?.setSpeechRate(0.95f)
                tts?.setPitch(1.0f)
                ready = true
                pendingText?.let { speak(it); pendingText = null }
            }
        }
    }

    /** Speak [text] in Arabic. If the engine is not ready yet, queue it. */
    fun speak(text: String) {
        if (text.isBlank()) return
        if (!ready) {
            pendingText = text
            return
        }
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "tanbeeh-${System.currentTimeMillis()}")
    }

    fun stop() {
        try { tts?.stop() } catch (_: Exception) { }
    }

    fun shutdown() {
        try { tts?.stop() } catch (_: Exception) { }
        try { tts?.shutdown() } catch (_: Exception) { }
        tts = null
        ready = false
    }

    companion object {
        /**
         * Strip emoji / symbols from a task title so TTS reads clean Arabic.
         * Keeps letters, digits, spaces and common punctuation only.
         */
        fun cleanForSpeech(text: String): String {
            return text.replace(Regex("[^\\p{L}\\p{N}\\s.,:;!?()\\-]"), "")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        /** "حان الآن ميعاد <title>" / pre-alarm phrase, from alarm extras. */
        fun phraseFor(title: String, isPre: Boolean, preMin: Int): String {
            val clean = cleanForSpeech(title)
            if (clean.isBlank()) return "حان الآن ميعاد التذكير"
            return if (isPre) {
                "تذكير مبكر: $clean بعد $preMin دقائق"
            } else {
                "حان الآن ميعاد $clean"
            }
        }
    }
}
