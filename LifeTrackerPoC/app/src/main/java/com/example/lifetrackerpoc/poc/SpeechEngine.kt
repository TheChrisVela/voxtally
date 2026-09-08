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
    private var isUserStopping = false
    private var isResultDelivered = false
    private var currentOnFinalResult: ((String) -> Unit)? = null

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
        isUserStopping = false
        isResultDelivered = false
        currentOnFinalResult = onFinalResult

        speechRecognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { Log.d(TAG, "Ready for speech") }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                _isListening.value = false
            }
            override fun onError(error: Int) {
                Log.d(TAG, "SpeechRecognizer error: $error (isUserStopping=$isUserStopping, isResultDelivered=$isResultDelivered)")
                _isListening.value = false
                val pendingText = _partialText.value?.trim().orEmpty()
                _partialText.value = null

                if (pendingText.isNotBlank() && !isResultDelivered) {
                    isResultDelivered = true
                    currentOnFinalResult?.invoke(pendingText)
                    return
                }

                if (isUserStopping ||
                    isResultDelivered ||
                    error == SpeechRecognizer.ERROR_NO_MATCH ||
                    error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                    error == SpeechRecognizer.ERROR_CLIENT
                ) {
                    Log.d(TAG, "Ignoring benign/stop error: $error")
                    return
                }

                onError("Speech recognition error code: $error")
            }
            override fun onResults(results: Bundle?) {
                _isListening.value = false
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = matches?.firstOrNull().orEmpty()
                _partialText.value = text
                if (text.isNotBlank() && !isResultDelivered) {
                    isResultDelivered = true
                    onFinalResult(text)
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
        if (_isListening.value) {
            _isListening.value = false
            isUserStopping = true
            val pending = _partialText.value?.trim().orEmpty()
            if (pending.isNotBlank() && !isResultDelivered) {
                isResultDelivered = true
                currentOnFinalResult?.invoke(pending)
            }
            try {
                recognizer?.stopListening()
            } catch (e: Exception) {
                Log.w(TAG, "Error stopping recognizer", e)
            }
        }
    }

    override fun destroy() {
        _isListening.value = false
        _partialText.value = null
        isUserStopping = true
        currentOnFinalResult = null
        try {
            recognizer?.destroy()
        } catch (e: Exception) {
            Log.w(TAG, "Error destroying recognizer", e)
        }
        recognizer = null
    }
}
