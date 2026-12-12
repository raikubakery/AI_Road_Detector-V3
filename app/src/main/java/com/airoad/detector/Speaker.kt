package com.airoad.detector

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Spoken alerts (Bahasa Malaysia or English) using the phone's built-in text-to-speech. */
class Speaker(ctx: Context) {
    @Volatile var enabled = false
    @Volatile var malay = true

    private var tts: TextToSpeech? = null
    @Volatile private var ready = false
    private var lastMs = 0L
    private var lastLevel = 0
    private val main = Handler(Looper.getMainLooper())

    init {
        tts = TextToSpeech(ctx) { status -> ready = status == TextToSpeech.SUCCESS }
    }

    fun say(msgMs: String, msgEn: String, level: Int, now: Long) {
        if (!enabled || !ready) return
        val gap = now - lastMs
        if (gap < 2500 || (gap < 6000 && level <= lastLevel)) return
        lastMs = now
        lastLevel = level
        val useMalay = malay
        main.post {
            val t = tts ?: return@post
            var text = msgEn
            if (useMalay) {
                val r = t.setLanguage(Locale("ms", "MY"))
                if (r >= TextToSpeech.LANG_AVAILABLE) text = msgMs else t.setLanguage(Locale.ENGLISH)
            } else {
                t.setLanguage(Locale.ENGLISH)
            }
            t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "roadsense")
        }
    }

    fun shutdown() {
        runCatching { tts?.stop(); tts?.shutdown() }
        tts = null
    }
}
