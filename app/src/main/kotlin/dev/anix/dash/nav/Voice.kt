package dev.anix.dash.nav

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dev.anix.dash.state.DashRepository
import java.util.Locale

/**
 * Speaks turn directions with the phone's own text-to-speech (works offline once a voice
 * is installed). Asks for short "duck" audio focus so music on this phone dips while it
 * speaks. Sound reaches the helmet when the headset is paired with this phone as its
 * second phone.
 */
class Voice(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)!!
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attrs).build()
    @Volatile private var ready = false
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (ready) setup() else DashRepository.log("Voice: text-to-speech not available ($status)")
    }

    private fun setup() {
        val locale = listOf(Locale("en", "IN"), Locale.UK, Locale.US).firstOrNull {
            tts.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE
        } ?: Locale.getDefault()
        tts.language = locale
        tts.setSpeechRate(1.05f)
        tts.setAudioAttributes(attrs)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) { audio.abandonAudioFocusRequest(focus) }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { audio.abandonAudioFocusRequest(focus) }
        })
    }

    fun say(text: String) {
        if (!ready || !DashRepository.state.value.voiceOn) return
        if (DashRepository.state.value.call?.hidden == false) return // a call is ringing on screen
        audio.requestAudioFocus(focus)
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nav-${System.nanoTime()}")
    }

    fun shutdown() {
        tts.stop(); tts.shutdown()
        audio.abandonAudioFocusRequest(focus)
    }
}
