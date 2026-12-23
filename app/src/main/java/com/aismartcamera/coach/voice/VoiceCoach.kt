package com.aismartcamera.coach.voice

import android.content.Context
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import com.aismartcamera.coach.data.VoiceLanguage
import java.util.Locale

/**
 * Smart TextToSpeech assistant supporting Hindi and English.
 * Prevents nagging by only speaking when the guidance key changes or after a cooldown.
 */
class VoiceCoach(context: Context) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var ready = false
    private var lastKey: String = ""
    private var lastSpokenAtMs: Long = 0L

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (ready) {
            tts?.setSpeechRate(1.02f)
        }
    }

    fun speakIfChanged(
        key: String,
        message: String,
        language: VoiceLanguage,
        enabled: Boolean,
        cooldownMs: Long = 3800L
    ) {
        if (!enabled || !ready || message.isBlank()) return
        val now = SystemClock.elapsedRealtime()
        if (key == lastKey && (now - lastSpokenAtMs) < cooldownMs * 2) return
        if (key != lastKey && (now - lastSpokenAtMs) < 1100L && key != "perfect") return

        lastKey = key
        lastSpokenAtMs = now
        val locale = if (language == VoiceLanguage.HINDI) Locale("hi", "IN") else Locale("en", "IN")
        tts?.language = locale
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "coach_$key")
    }

    fun speakImmediate(message: String, language: VoiceLanguage, enabled: Boolean) {
        if (!enabled || !ready || message.isBlank()) return
        val locale = if (language == VoiceLanguage.HINDI) Locale("hi", "IN") else Locale("en", "IN")
        tts?.language = locale
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "coach_now")
        lastSpokenAtMs = SystemClock.elapsedRealtime()
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        ready = false
    }
}
