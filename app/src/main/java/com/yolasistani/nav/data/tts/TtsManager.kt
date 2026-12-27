package com.yolasistani.nav.data.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Türkçe sesli yönlendirme yöneticisi (Android TextToSpeech).
 * Motor henüz hazır değilken gelen komutlar kısa bir kuyrukta bekletilir.
 */
class TtsManager(context: Context) {

    private var engine: TextToSpeech? = null
    private var ready: Boolean = false
    private val pending = ArrayDeque<String>()

    /** Kullanıcı sesi kapatabilir. */
    var isEnabled: Boolean = true

    init {
        engine = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val tts = engine
                if (tts != null) {
                    val turkish = Locale.forLanguageTag("tr-TR")
                    val result = tts.setLanguage(turkish)
                    if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                        tts.setLanguage(Locale.getDefault())
                    }
                    tts.setSpeechRate(1.05f)
                    tts.setPitch(1.0f)
                    ready = true
                    while (pending.isNotEmpty()) {
                        speakInternal(pending.removeFirst(), interrupt = true)
                    }
                }
            }
        }
    }

    /** Metni okur. interrupt=true ise mevcut anonsu keser. */
    fun speak(text: String, interrupt: Boolean = true) {
        if (!isEnabled || text.isBlank()) return
        if (!ready) {
            if (pending.size < 5) pending.addLast(text)
            return
        }
        speakInternal(text, interrupt)
    }

    private fun speakInternal(text: String, interrupt: Boolean) {
        val tts = engine ?: return
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f) }
        val queueMode = if (interrupt) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        tts.speak(text, queueMode, params, "yol_asistani_${System.currentTimeMillis()}")
    }

    fun stop() {
        pending.clear()
        engine?.stop()
    }

    fun shutdown() {
        ready = false
        pending.clear()
        engine?.stop()
        engine?.shutdown()
        engine = null
    }
}
