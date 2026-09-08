package com.example.lifetrackerpoc.poc

import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

class HybridCommandParser(
    private val regexParser: RegexCommandParser = RegexCommandParser(),
    private val llmParserProvider: () -> CommandParser = { LlmCommandParser() }
) : CommandParser {

    private val llmParser: CommandParser by lazy { llmParserProvider() }

    companion object {
        private const val TAG = "HybridCommandParser"
    }

    override fun parse(
        text: String,
        speakerName: String,
        players: List<Player>
    ): Flow<CommandParserEvent> = flow {
        // Step 1: Attempt fast, deterministic regex match (0ms latency, zero battery drain)
        val regexActions = regexParser.parseTextToActions(text, speakerName, players)
        if (regexActions.isNotEmpty()) {
            for (action in regexActions) {
                emit(CommandParserEvent.Action(action))
            }
            emit(CommandParserEvent.Finished("⚡ Fast Path (Regex)"))
            return@flow
        }

        // Step 2: Fall back to on-device Gemini Nano if regex did not hit a known template
        Log.d(TAG, "Regex pattern missed for \"$text\", routing to LLM fallback...")
        llmParser.parse(text, speakerName, players).collect { event ->
            if (event is CommandParserEvent.Finished) {
                emit(CommandParserEvent.Finished("🤖 LLM Fallback: ${event.rawDetails}"))
            } else {
                emit(event)
            }
        }
    }
}
