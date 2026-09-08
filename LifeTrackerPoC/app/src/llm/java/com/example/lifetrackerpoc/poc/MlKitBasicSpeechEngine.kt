package com.example.lifetrackerpoc.poc

import android.content.Context
import android.util.Log
import com.google.mlkit.genai.common.audio.AudioSource
import com.google.mlkit.genai.speechrecognition.SpeechRecognition
import com.google.mlkit.genai.speechrecognition.SpeechRecognizer
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerRequest
import com.google.mlkit.genai.speechrecognition.SpeechRecognizerResponse
import com.google.mlkit.genai.speechrecognition.speechRecognizerOptions
import com.google.mlkit.genai.speechrecognition.speechRecognizerRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale

class MlKitBasicSpeechEngine(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
) : SpeechEngine {

    companion object {
        private const val TAG = "MlKitBasicSpeech"
    }

    private val _isListening = MutableStateFlow(false)
    override val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _partialText = MutableStateFlow<String?>(null)
    override val partialText: StateFlow<String?> = _partialText.asStateFlow()

    private var recognitionJob: Job? = null

    private val recognizer: SpeechRecognizer by lazy {
        val options = speechRecognizerOptions {
            preferredMode = SpeechRecognizerOptions.Mode.MODE_BASIC
            locale = Locale.US
        }
        SpeechRecognition.getClient(options)
    }

    override fun startListening(onFinalResult: (String) -> Unit, onError: (String) -> Unit) {
        recognitionJob?.cancel()
        _isListening.value = true
        _partialText.value = null

        val request = speechRecognizerRequest {
            audioSource = AudioSource.fromMic()
        }

        recognitionJob = scope.launch {
            try {
                recognizer.startRecognition(request).collect { response ->
                    when (response) {
                        is SpeechRecognizerResponse.PartialTextResponse -> {
                            Log.d(TAG, "Partial: ${response.text}")
                            _partialText.value = response.text
                        }
                        is SpeechRecognizerResponse.FinalTextResponse -> {
                            Log.d(TAG, "Final: ${response.text}")
                            _isListening.value = false
                            _partialText.value = response.text
                            if (response.text.isNotBlank()) {
                                onFinalResult(response.text)
                            } else {
                                onError("No speech recognized.")
                            }
                        }
                        is SpeechRecognizerResponse.ErrorResponse -> {
                            Log.e(TAG, "Error: ${response.e.message}", response.e)
                            _isListening.value = false
                            _partialText.value = null
                            val errorMsg = response.e.message.orEmpty()
                            if (!errorMsg.contains("cancel", ignoreCase = true)) {
                                onError(response.e.message ?: "Speech recognition error")
                            }
                        }
                        is SpeechRecognizerResponse.CompletedResponse -> {
                            Log.d(TAG, "Completed")
                            _isListening.value = false
                        }
                    }
                }
            } catch (e: CancellationException) {
                Log.d(TAG, "Recognition job cancelled normally")
            } catch (e: Exception) {
                Log.e(TAG, "Exception during speech recognition", e)
                _isListening.value = false
                _partialText.value = null
                onError(e.message ?: "Recognition failed")
            }
        }
    }

    override fun stopListening() {
        if (_isListening.value) {
            _isListening.value = false
            scope.launch {
                try {
                    recognizer.stopRecognition()
                } catch (e: CancellationException) {
                    // Ignore
                } catch (e: Exception) {
                    Log.w(TAG, "Error stopping recognition", e)
                }
            }
        }
    }

    override fun destroy() {
        _isListening.value = false
        _partialText.value = null
        recognitionJob?.cancel()
        recognitionJob = null
        try {
            recognizer.close()
        } catch (e: Exception) {
            Log.w(TAG, "Error closing recognizer", e)
        }
    }
}
