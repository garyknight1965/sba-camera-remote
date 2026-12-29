package nl.sba.cam

import android.content.Context
import android.media.*
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Says warnings the way a sat nav does: the music goes quiet for a moment and comes back. */
class Speaker(ctx: Context) {
    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val how = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(how).build()
    private val early = ArrayList<String>()
    private var ok = false
    private var open = 0
    private var n = 0
    @Volatile var problem = ""; private set
    private val tts: TextToSpeech = TextToSpeech(ctx.applicationContext) { started(it) }

    private fun started(s: Int) = synchronized(early) {
        if (s != TextToSpeech.SUCCESS) { problem = "This phone's text-to-speech isn't working"; return@synchronized }
        if (tts.setLanguage(Locale.UK) < 0 && tts.setLanguage(Locale.US) < 0) problem = "Install an English voice in the phone's text-to-speech settings"
        tts.setAudioAttributes(how)
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) = finished()
            @Deprecated("Old Android") override fun onError(id: String?) = finished()
            override fun onStop(id: String?, cut: Boolean) = finished()
        })
        ok = true
        early.forEach { speak(it) }; early.clear()
    }
    private fun finished() { synchronized(early) { open--; if (open <= 0) { open = 0; audio.abandonAudioFocusRequest(focus) } } }

    fun say(text: String) = synchronized(early) { if (ok) speak(text) else if (problem.isEmpty()) early.add(text) }
    private fun speak(text: String) {
        if (open++ == 0) audio.requestAudioFocus(focus)
        if (tts.speak(text, TextToSpeech.QUEUE_ADD, Bundle(), "w${n++}") != TextToSpeech.SUCCESS) finished()
    }
    fun close() { try { tts.stop(); tts.shutdown(); audio.abandonAudioFocusRequest(focus) } catch (_: Exception) {} }
}
