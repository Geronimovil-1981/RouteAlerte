package com.routealerte.app.nav

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Annonces vocales en français. */
class Speaker(context: Context) {
    private var ready = false
    private lateinit var tts: TextToSpeech

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts.language = Locale.FRANCE
                ready = true
            }
        }
    }

    var enabled = true

    fun speak(text: String) {
        if (ready && enabled) tts.speak(text, TextToSpeech.QUEUE_ADD, null, text.hashCode().toString())
    }

    fun shutdown() {
        tts.stop()
        tts.shutdown()
    }
}
