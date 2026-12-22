package io.github.adamstottdev.tvspotlight.assistant

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionListener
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
 * Android requires an assistant to name a speech recogniser, and makes it the TV's default
 * whenever TV Spotlight is installed or updated. So that voice search keeps working in other
 * apps, this one passes every request on to the TV's own recogniser (Google's).
 */
class SpotlightRecognitionService : RecognitionService() {

    private var inner: SpeechRecognizer? = null

    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) {
        listener ?: return
        val target = otherRecognizer()
        if (target == null) {
            listener.error(SpeechRecognizer.ERROR_CLIENT)
            return
        }
        inner?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(this, target)
        inner = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = listener.readyForSpeech(params ?: Bundle())
            override fun onBeginningOfSpeech() = listener.beginningOfSpeech()
            override fun onRmsChanged(rmsdB: Float) = listener.rmsChanged(rmsdB)
            override fun onBufferReceived(buffer: ByteArray?) { buffer?.let(listener::bufferReceived) }
            override fun onEndOfSpeech() = listener.endOfSpeech()
            override fun onError(error: Int) = listener.error(error)
            override fun onResults(results: Bundle?) = listener.results(results ?: Bundle())
            override fun onPartialResults(partialResults: Bundle?) = listener.partialResults(partialResults ?: Bundle())
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(recognizerIntent ?: Intent())
    }

    override fun onStopListening(listener: Callback?) {
        inner?.stopListening()
    }

    override fun onCancel(listener: Callback?) {
        inner?.cancel()
    }

    override fun onDestroy() {
        inner?.destroy()
        inner = null
        super.onDestroy()
    }

    private fun otherRecognizer(): ComponentName? =
        packageManager.queryIntentServices(Intent(SERVICE_INTERFACE), 0)
            .map { ComponentName(it.serviceInfo.packageName, it.serviceInfo.name) }
            .firstOrNull { it.packageName != packageName }
}
