package com.example.lifetrackerpoc.poc

import android.util.Log
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.SystemInstruction
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

class LlmCommandParser : CommandParser {

    companion object {
        private const val TAG = "LlmCommandParser"
    }

    private val generativeModel by lazy { Generation.getClient() }

    override fun parse(
        text: String,
        speakerName: String,
        players: List<Player>
    ): Flow<CommandParserEvent> = flow {
        Log.d(TAG, "Starting parse for input: \"$text\" (speaker: $speakerName)")
        try {
            withTimeout(25_000L) {
                val playerMappings = players.mapIndexed { idx, p -> "P${idx + 1}=${p.name}" }.joinToString(", ")

                val systemPrompt = """
                    You are a MTG life tracker DSL compiler.
                    Output ONLY raw DSL lines. NEVER output markdown, bullets, or conversational text.

                    DSL format: ACT|TGT|VAL
                    Actions:
                    - DMG: Damage or lose life
                    - GN: Gain life
                    - SET: Set life total directly
                    - HLV: Halve life
                    - DBL: Double life
                    - PSN: Poison counters (NEVER use CMD for poison)
                    - CMD: Commander combat damage. TGT MUST be SOURCE>TARGET (e.g. S>P2, P4>S, P3>P2) indicating which player's commander dealt damage to which player.

                    Targets: S (speaker), OPP (opponents), ALL, P1..Pn.
                    Speaker is S ($speakerName). Players: $playerMappings.

                    Examples:
                    Command: "Chris has 3 poison counters"
                    DSL: PSN|P1|3

                    Command: "I take 3 damage"
                    DSL: DMG|S|3

                    Command: "I gain 5 life"
                    DSL: GN|S|5

                    Command: "Set everyone's life to 2"
                    DSL: SET|ALL|2

                    Command: "Set Chris's life to 20"
                    DSL: SET|P1|20

                    Command: "Halve my life"
                    DSL: HLV|S

                    Command: "Double Sarah's life"
                    DSL: DBL|P2

                    Command: "Give Mike 2 poison"
                    DSL: PSN|P3|2

                    Command: "Sarah takes 4 commander damage from me"
                    DSL: CMD|S>P2|4

                    Command: "I hit Sarah for 4 commander damage"
                    DSL: CMD|S>P2|4

                    Command: "John's commander hits me for 10"
                    DSL: CMD|P4>S|10

                    Command: "I take 10 commander damage from John"
                    DSL: CMD|P4>S|10

                    Command: "Mike's commander deals 5 damage to Sarah"
                    DSL: CMD|P3>P2|5

                    Command: "Each opponent loses 1"
                    DSL: DMG|OPP|1
                """.trimIndent()

                val baseRequest = generateContentRequest(
                    SystemInstruction(systemPrompt),
                    TextPart("Command: \"$text\"\nDSL:")
                ) {
                    temperature = 0.0f
                    maxOutputTokens = 64
                }

                val parser = DslStreamParser(players, speakerName)
                val rawDslBuilder = StringBuilder()

                generativeModel.generateContentStream(baseRequest)
                    .collect { chunk ->
                        val chunkText = chunk.candidates.firstOrNull()?.text.orEmpty()
                        Log.d(TAG, "Chunk received: \"$chunkText\"")
                        if (chunkText.isNotEmpty()) {
                            rawDslBuilder.append(chunkText)
                            val actions = parser.processChunk(chunkText)
                            for (action in actions) {
                                emit(CommandParserEvent.Action(action))
                            }
                        }
                    }

                for (action in parser.finish()) {
                    emit(CommandParserEvent.Action(action))
                }

                val finalDsl = rawDslBuilder.toString().trim()
                Log.d(TAG, "Finished parsing with DSL: \"$finalDsl\"")
                emit(CommandParserEvent.Finished(finalDsl))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Parsing timed out after 25s for input: \"$text\"", e)
            emit(CommandParserEvent.Error("Model timed out. Try a simpler phrase."))
        } catch (e: Exception) {
            Log.e(TAG, "Parsing failed for input: \"$text\"", e)
            emit(CommandParserEvent.Error("Model Error: ${e.message}"))
        }
    }
}
