package io.github.adamstottdev.tvspotlight.assistant

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer
import io.github.adamstottdev.tvspotlight.search.SearchActivity

/**
 * TV Spotlight as the TV's assistant. Android keeps an assistant's service running, so the
 * popup opens straight away from the mic button, without the system's waiting animation.
 */
class SpotlightInteractionService : VoiceInteractionService()

class SpotlightSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = SpotlightSession(this)
}

/** The mic button starts a session: open the popup and step aside. */
class SpotlightSession(context: Context) : VoiceInteractionSession(context) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        val intent = Intent(context, SearchActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            startAssistantActivity(intent)
        } catch (e: Exception) {
            context.startActivity(intent)
        }
        hide()
    }
}

/**
 * Android requires an assistant to name a speech recogniser. TV Spotlight uses the TV's own
 * (Google's) for listening, so this one only reports that it can't help.
 */
class SpotlightRecognitionService : RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        listener?.error(SpeechRecognizer.ERROR_CLIENT)
    }

    override fun onCancel(listener: Callback?) {}
    override fun onStopListening(listener: Callback?) {}
}
