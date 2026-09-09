package email.vela.voxtally.poc

import android.content.Context

object SpeechEngineProvider {
    fun create(context: Context): SpeechEngine = AdaptiveSpeechEngine(context)
}
