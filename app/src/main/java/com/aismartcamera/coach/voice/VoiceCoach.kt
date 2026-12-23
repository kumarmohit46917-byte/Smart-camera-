package com.aismartcamera.coach.voice

import android.content.Context
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import com.aismartcamera.coach.data.VoiceLanguage
import java.util.Locale

class VoiceCoach(context: Context) : TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var ready = false
    private var lastKey: String = ""
    private var lastMessage: String = ""
    private var lastLanguage: VoiceLanguage = VoiceLanguage.HINDI
    private var lastSpokenAtMs: Long = 0L

    override fun onInit(status: Int) {
        ready = status == TextToSpeech.SUCCESS
        if (ready) tts?.setSpeechRate(1.0f)
    }

    fun speakIfChanged(
        key: String,
        message: String,
        language: VoiceLanguage,
        enabled: Boolean,
        speed: Float = 1.0f,
        cooldownMs: Long = 4200L
    ) {
        if (!enabled || !ready || message.isBlank()) return
        val now = SystemClock.elapsedRealtime()
        if (key == lastKey && (now - lastSpokenAtMs) < cooldownMs * 2) return
        if (key != lastKey && (now - lastSpokenAtMs) < 1100L && key != "perfect") return

        lastKey = key
        lastMessage = message
        lastLanguage = language
        lastSpokenAtMs = now
        val locale = if (language == VoiceLanguage.HINDI) Locale("hi", "IN") else Locale("en", "IN")
        tts?.language = locale
        tts?.setSpeechRate(speed.coerceIn(0.75f, 1.35f))
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "coach_$key")
    }

    fun speakImmediate(message: String, language: VoiceLanguage, enabled: Boolean, speed: Float = 1.0f) {
        if (!enabled || !ready || message.isBlank()) return
        lastMessage = message
        lastLanguage = language
        val locale = if (language == VoiceLanguage.HINDI) Locale("hi", "IN") else Locale("en", "IN")
        tts?.language = locale
        tts?.setSpeechRate(speed.coerceIn(0.75f, 1.35f))
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "coach_now")
        lastSpokenAtMs = SystemClock.elapsedRealtime()
    }

    fun replayLast(speed: Float = 1.0f) {
        if (!ready || lastMessage.isBlank()) return
        val locale = if (lastLanguage == VoiceLanguage.HINDI) Locale("hi", "IN") else Locale("en", "IN")
        tts?.language = locale
        tts?.setSpeechRate(speed.coerceIn(0.75f, 1.35f))
        tts?.speak(lastMessage, TextToSpeech.QUEUE_FLUSH, null, "coach_replay")
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        ready = false
    }
}
