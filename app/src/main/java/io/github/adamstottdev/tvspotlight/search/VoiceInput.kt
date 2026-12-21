package io.github.adamstottdev.tvspotlight.search

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** Android's speech recognition, reporting words as they're heard. */
class VoiceInput(
    private val context: Context,
    private val listener: Listener,
) {
    interface Listener {
        fun onListening()
        fun onPartial(text: String)
        fun onFinal(text: String)
        /** Nothing was heard, or recognition failed. [message] is for the user. */
        fun onStopped(message: String?)
    }

    private var recognizer: SpeechRecognizer? = null

    val isAvailable: Boolean get() = recognizerComponent() != null

    /**
     * The TV's own speech recogniser. Once TV Spotlight is the assistant, Android makes its
     * placeholder recogniser the default, so pick another one explicitly.
     */
    private fun recognizerComponent(): ComponentName? {
        val services = context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
            .map { ComponentName(it.serviceInfo.packageName, it.serviceInfo.name) }
            .filter { it.packageName != context.packageName }
        val default = Settings.Secure.getString(context.contentResolver, "voice_recognition_service")
            ?.let(ComponentName::unflattenFromString)
        return default?.takeIf { it in services } ?: services.firstOrNull()
    }

    var isListening = false
        private set

    fun start() {
        stop()
        val r = SpeechRecognizer.createSpeechRecognizer(context, recognizerComponent())
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListening = true
                listener.onListening()
            }

            override fun onPartialResults(partialResults: Bundle?) {
                best(partialResults)?.let(listener::onPartial)
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                val text = best(results)
                if (text.isNullOrBlank()) listener.onStopped(null) else listener.onFinal(text)
            }

            override fun onError(error: Int) {
                isListening = false
                listener.onStopped(errorMessage(error))
            }

            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        r.startListening(intent)
    }

    fun stop() {
        isListening = false
        recognizer?.run {
            cancel()
            destroy()
        }
        recognizer = null
    }

    private fun best(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    private fun errorMessage(error: Int): String? = when (error) {
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> null
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is off"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Voice needs the internet"
        SpeechRecognizer.ERROR_AUDIO -> "Couldn't hear the microphone"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Voice is busy, try again"
        else -> "Voice didn't work ($error)"
    }
}
