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
    private var isUserStopping = false
    private var isResultDelivered = false
    private var currentOnFinalResult: ((String) -> Unit)? = null
    private var currentOnError: ((String) -> Unit)? = null

    private val recognizer: SpeechRecognizer by lazy {
        val options = speechRecognizerOptions {
            preferredMode = SpeechRecognizerOptions.Mode.MODE_ADVANCED
            locale = Locale.US
        }
        SpeechRecognition.getClient(options)
    }

    override fun startListening(onFinalResult: (String) -> Unit, onError: (String) -> Unit) {
        recognitionJob?.cancel()
        _isListening.value = true
        _partialText.value = null
        isUserStopping = false
        isResultDelivered = false
        currentOnFinalResult = onFinalResult
        currentOnError = onError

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
                            val finalText = response.text.trim()
                            Log.d(TAG, "FinalTextResponse: \"$finalText\"")
                            _isListening.value = false
                            _partialText.value = finalText
                            scope.launch {
                                try {
                                    recognizer.stopRecognition()
                                } catch (e: Exception) {
                                    Log.w(TAG, "Error stopping recognition after final text", e)
                                }
                                recognitionJob?.cancel()
                                if (finalText.isNotBlank() && !isResultDelivered) {
                                    isResultDelivered = true
                                    onFinalResult(finalText)
                                }
                            }
                        }
                        is SpeechRecognizerResponse.ErrorResponse -> {
                            val errorMsg = response.e.message.orEmpty()
                            Log.d(TAG, "ErrorResponse: $errorMsg (isUserStopping=$isUserStopping, isResultDelivered=$isResultDelivered)")
                            _isListening.value = false
                            val pendingText = _partialText.value?.trim().orEmpty()
                            _partialText.value = null

                            scope.launch {
                                try {
                                    recognizer.stopRecognition()
                                } catch (e: Exception) {
                                    // Ignore
                                }
                                recognitionJob?.cancel()

                                // If user spoke before stop/timeout and result hasn't been emitted yet, commit partial text
                                if (pendingText.isNotBlank() && !isResultDelivered) {
                                    Log.d(TAG, "Committing pending partial text as final result: \"$pendingText\"")
                                    isResultDelivered = true
                                    onFinalResult(pendingText)
                                    return@launch
                                }

                                // Suppress expected benign errors (user stopped manually, timeout with no speech, cancellation)
                                val isBenign = isUserStopping ||
                                    isResultDelivered ||
                                    errorMsg.contains("NO_SPEECH", ignoreCase = true) ||
                                    errorMsg.contains("cancel", ignoreCase = true)

                                if (isBenign) {
                                    Log.d(TAG, "Benign or user-initiated cancellation: $errorMsg")
                                } else {
                                    Log.e(TAG, "Unrecoverable speech error: $errorMsg", response.e)
                                    onError(response.e.message ?: "Speech recognition error")
                                }
                            }
                        }
                        is SpeechRecognizerResponse.CompletedResponse -> {
                            Log.d(TAG, "Completed")
                            _isListening.value = false
                            val pendingText = _partialText.value?.trim().orEmpty()
                            _partialText.value = null
                            scope.launch {
                                try {
                                    recognizer.stopRecognition()
                                } catch (e: Exception) {
                                    // Ignore
                                }
                                recognitionJob?.cancel()
                                if (pendingText.isNotBlank() && !isResultDelivered) {
                                    isResultDelivered = true
                                    onFinalResult(pendingText)
                                }
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                Log.d(TAG, "Recognition job cancelled normally")
            } catch (e: Exception) {
                Log.e(TAG, "Exception during speech recognition", e)
                _isListening.value = false
                val pendingText = _partialText.value?.trim().orEmpty()
                _partialText.value = null
                scope.launch {
                    try {
                        recognizer.stopRecognition()
                    } catch (ignore: Exception) {}
                    if (pendingText.isNotBlank() && !isResultDelivered) {
                        isResultDelivered = true
                        onFinalResult(pendingText)
                    } else if (!isUserStopping && !isResultDelivered) {
                        onError(e.message ?: "Recognition failed")
                    }
                }
            }
        }
    }

    override fun stopListening() {
        if (_isListening.value || recognitionJob?.isActive == true) {
            _isListening.value = false
            isUserStopping = true
            val pendingText = _partialText.value?.trim().orEmpty()
            _partialText.value = null
            scope.launch {
                try {
                    recognizer.stopRecognition()
                } catch (e: CancellationException) {
                    // Ignore
                } catch (e: Exception) {
                    Log.w(TAG, "Error stopping recognition", e)
                }
                recognitionJob?.cancel()
                if (pendingText.isNotBlank() && !isResultDelivered) {
                    Log.d(TAG, "User pressed stop; delivering pending text after stopping: \"$pendingText\"")
                    isResultDelivered = true
                    currentOnFinalResult?.invoke(pendingText)
                }
            }
        }
    }

    override fun destroy() {
        _isListening.value = false
        _partialText.value = null
        isUserStopping = true
        currentOnFinalResult = null
        currentOnError = null
        recognitionJob?.cancel()
        recognitionJob = null
        try {
            recognizer.close()
        } catch (e: Exception) {
            Log.w(TAG, "Error closing recognizer", e)
        }
    }
}
