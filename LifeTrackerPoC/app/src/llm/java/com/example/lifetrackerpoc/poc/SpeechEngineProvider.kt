package com.example.lifetrackerpoc.poc

import android.content.Context

object SpeechEngineProvider {
    fun create(context: Context): SpeechEngine = MlKitBasicSpeechEngine(context)
}
