package email.vela.voxtally.poc

import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

class AdaptiveCommandParser(
    private val regexParser: RegexCommandParser = RegexCommandParser(),
    private val llmParserProvider: () -> CommandParser = { LlmCommandParser() }
) : CommandParser {

    private val llmParser: CommandParser by lazy { llmParserProvider() }
    private var llmUnavailable = false

    companion object {
        private const val TAG = "AdaptiveCommandParser"
    }

    override fun parse(
        text: String,
        speakerName: String,
        players: List<Player>
    ): Flow<CommandParserEvent> = flow {
        // If device has previously failed AICore / model check, route immediately to regex
        if (llmUnavailable) {
            Log.d(TAG, "Nano AI unavailable on this device, using regex parser directly")
            val regexActions = regexParser.parseTextToActions(text, speakerName, players)
            if (regexActions.isNotEmpty()) {
                for (action in regexActions) {
                    emit(CommandParserEvent.Action(action))
                }
                emit(CommandParserEvent.Finished("⚡ Deterministic (Regex)"))
            } else {
                emit(CommandParserEvent.Error("Command not recognized: \"$text\""))
            }
            return@flow
        }

        Log.d(TAG, "Attempting Nano on-device AI parse for: \"$text\"")
        var failed = false
        var failureReason: String? = null
        val emittedEvents = mutableListOf<CommandParserEvent>()
        var actionCount = 0

        try {
            llmParser.parse(text, speakerName, players).collect { event ->
                when (event) {
                    is CommandParserEvent.Action -> {
                        actionCount++
                        emittedEvents.add(event)
                    }
                    is CommandParserEvent.Finished -> {
                        emittedEvents.add(event)
                    }
                    is CommandParserEvent.Error -> {
                        failed = true
                        failureReason = event.message
                    }
                }
            }
        } catch (e: Throwable) {
            failed = true
            failureReason = e.message ?: "Unknown LLM error"
        }

        // If LLM succeeded without errors and produced at least one action, emit its results
        if (!failed && actionCount > 0) {
            for (event in emittedEvents) {
                emit(event)
            }
            return@flow
        }

        // If LLM failed or produced 0 actions, fall back to deterministic regex parser
        Log.w(TAG, "Nano AI failed or produced no actions ($failureReason). Falling back to deterministic regex parser...")

        // Mark LLM as unavailable if the error is a missing model or hardware incompatibility
        if (failureReason?.contains("Model Error", ignoreCase = true) == true ||
            failureReason?.contains("606", ignoreCase = true) == true ||
            failureReason?.contains("not available", ignoreCase = true) == true
        ) {
            llmUnavailable = true
        }

        val regexActions = regexParser.parseTextToActions(text, speakerName, players)
        if (regexActions.isNotEmpty()) {
            for (action in regexActions) {
                emit(CommandParserEvent.Action(action))
            }
            emit(CommandParserEvent.Finished("⚡ Fallback: Regex"))
        } else if (failed) {
            emit(CommandParserEvent.Error(failureReason ?: "Could not parse command"))
        } else {
            // Emitted events when LLM finished with 0 actions and regex had no match
            for (event in emittedEvents) {
                emit(event)
            }
        }
    }
}
