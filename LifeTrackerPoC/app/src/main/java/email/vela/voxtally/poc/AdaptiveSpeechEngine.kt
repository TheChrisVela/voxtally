package email.vela.voxtally.poc

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AdaptiveSpeechEngine(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
) : SpeechEngine {

    companion object {
        private const val TAG = "AdaptiveSpeechEngine"
    }

    private val mlKitEngine: MlKitBasicSpeechEngine by lazy {
        MlKitBasicSpeechEngine(context, scope)
    }

    private val systemEngine: SystemSpeechEngine by lazy {
        SystemSpeechEngine(context)
    }

    private var mlKitFailed = false
    private var activeEngine: SpeechEngine? = null

    private val _isListening = MutableStateFlow(false)
    override val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _partialText = MutableStateFlow<String?>(null)
    override val partialText: StateFlow<String?> = _partialText.asStateFlow()

    init {
        scope.launch {
            mlKitEngine.isListening.collect { listening ->
                if (activeEngine == mlKitEngine) {
                    _isListening.value = listening
                }
            }
        }
        scope.launch {
            mlKitEngine.partialText.collect { text ->
                if (activeEngine == mlKitEngine) {
                    _partialText.value = text
                }
            }
        }
        scope.launch {
            systemEngine.isListening.collect { listening ->
                if (activeEngine == systemEngine) {
                    _isListening.value = listening
                }
            }
        }
        scope.launch {
            systemEngine.partialText.collect { text ->
                if (activeEngine == systemEngine) {
                    _partialText.value = text
                }
            }
        }
    }

    override fun startListening(onFinalResult: (String) -> Unit, onError: (String) -> Unit) {
        if (mlKitFailed) {
            Log.d(TAG, "Using SystemSpeechEngine (ML Kit previously unavailable)")
            activeEngine = systemEngine
            systemEngine.startListening(onFinalResult, onError)
            return
        }

        try {
            Log.d(TAG, "Attempting ML Kit GenAI speech...")
            activeEngine = mlKitEngine
            mlKitEngine.startListening(
                onFinalResult = onFinalResult,
                onError = { errorMsg ->
                    Log.w(TAG, "ML Kit speech failed with: \"$errorMsg\". Falling back to SystemSpeechEngine...")
                    mlKitFailed = true
                    try {
                        mlKitEngine.stopListening()
                    } catch (ignore: Exception) {}
                    activeEngine = systemEngine
                    systemEngine.startListening(onFinalResult, onError)
                }
            )
        } catch (e: Throwable) {
            Log.w(TAG, "Failed to start ML Kit speech engine (${e.message}). Falling back to SystemSpeechEngine...", e)
            mlKitFailed = true
            activeEngine = systemEngine
            systemEngine.startListening(onFinalResult, onError)
        }
    }

    override fun stopListening() {
        activeEngine?.stopListening()
    }

    override fun destroy() {
        mlKitEngine.destroy()
        systemEngine.destroy()
        activeEngine = null
    }
}
