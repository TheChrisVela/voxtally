package com.example.lifetrackerpoc.poc

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface SpeechEngine {
    val isListening: StateFlow<Boolean>
    val partialText: StateFlow<String?>
    fun startListening(onFinalResult: (String) -> Unit, onError: (String) -> Unit)
    fun stopListening()
    fun destroy()
}

class SystemSpeechEngine(private val context: Context) : SpeechEngine {

    companion object {
        private const val TAG = "SystemSpeechEngine"
    }

    private val _isListening = MutableStateFlow(false)
    override val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _partialText = MutableStateFlow<String?>(null)
    override val partialText: StateFlow<String?> = _partialText.asStateFlow()

    private var recognizer: SpeechRecognizer? = null

    override fun startListening(onFinalResult: (String) -> Unit, onError: (String) -> Unit) {
        destroy()
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError("Speech recognition not available on this device.")
            return
        }

        val speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = speechRecognizer
        _isListening.value = true
        _partialText.value = null

        speechRecognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { Log.d(TAG, "Ready for speech") }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                _isListening.value = false
            }
            override fun onError(error: Int) {
                Log.e(TAG, "SpeechRecognizer error: $error")
                _isListening.value = false
                _partialText.value = null
                onError("Speech recognition error code: $error")
            }
            override fun onResults(results: Bundle?) {
                _isListening.value = false
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = matches?.firstOrNull().orEmpty()
                _partialText.value = text
                if (text.isNotBlank()) {
                    onFinalResult(text)
                } else {
                    onError("No speech recognized.")
                }
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = matches?.firstOrNull()
                if (!text.isNullOrBlank()) {
                    _partialText.value = text
                }
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

        speechRecognizer.startListening(intent)
    }

    override fun stopListening() {
        _isListening.value = false
        recognizer?.stopListening()
    }

    override fun destroy() {
        _isListening.value = false
        _partialText.value = null
        recognizer?.destroy()
        recognizer = null
    }
}
