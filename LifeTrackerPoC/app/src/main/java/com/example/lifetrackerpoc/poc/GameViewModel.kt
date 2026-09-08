package com.example.lifetrackerpoc.poc

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.floor

// ML Kit imports
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.SystemInstruction
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import com.google.mlkit.genai.prompt.generateTypedContentRequest

class GameViewModel : ViewModel() {

    companion object {
        private const val TAG = "GameViewModel"
    }

    private val _state = MutableStateFlow(GameState())
    val state: StateFlow<GameState> = _state.asStateFlow()

    private val stateHistory = ArrayDeque<GameState>()

    private val generativeModel = Generation.getClient()

    fun processIntent(intent: GameIntent) {
        when (intent) {
            is GameIntent.StartGame -> {
                val initialPlayers = intent.playerNames.map { 
                    Player(id = UUID.randomUUID().toString(), name = it, life = intent.startingLife) 
                }
                _state.update { it.copy(isSetupPhase = false, players = initialPlayers) }
                stateHistory.clear()
            }
            is GameIntent.SubmitTextCommand -> extractActionFromText(intent.text, intent.speakerName)
            is GameIntent.ApplyExtractedTurn -> applyTurn(intent.turn, intent.originalText, intent.speakerName)
            is GameIntent.ShowError -> _state.update { it.copy(isLoading = false, errorMessage = intent.message) }
            is GameIntent.ClearError -> _state.update { it.copy(errorMessage = null) }
            
            is GameIntent.UndoLastAction -> {
                if (stateHistory.isNotEmpty()) {
                    val previousState = stateHistory.removeLast()
                    _state.value = previousState.copy(isLoading = false, errorMessage = null)
                } else {
                    processIntent(GameIntent.ShowError("Nothing to undo!"))
                }
            }
        }
    }

    private fun extractActionFromText(text: String, speakerName: String) {
        _state.update { it.copy(isLoading = true, errorMessage = null) }
        
        viewModelScope.launch {
            try {
                kotlinx.coroutines.withTimeout(15_000L) {
                val playersContext = _state.value.players.joinToString(", ") { "${it.name} (${it.life} life)" }
                val opponentNames = _state.value.players
                    .filter { it.name != speakerName }
                    .joinToString(", ") { "\"${it.name}\"" }
                
                val systemPrompt = """
                    You are a Magic: The Gathering game state parser.
                    Current players: $playersContext.
                    The speaker is "$speakerName". The opponents are [$opponentNames].

                    OUTPUT FORMAT: Use minified JSON keys.
                    - "a" = list of actions
                    - "t" = target list. Use player names, OR the alias "opp" (all opponents) or "all" (every player).
                    - "op" = operation type. One of: dmg, hl, drn, set, swp, hlv
                    - "v" = numeric value/amount. Omit for swaps.
                    - "r" = rounding direction. "u" for up, "d" for down. Omit if not applicable.

                    OPERATION TYPES:
                    - "dmg": Subtract life from targets. Also use for "pay life", "lose life".
                    - "hl": Add life to targets.
                    - "drn": Subtract life from targets AND speaker gains that total. Use for Extort, lifelink drain, "gain life for each life lost."
                    - "set": Set a player's life to an exact value.
                    - "swp": Swap life totals between exactly two players. Put both names in "t".
                    - "hlv": Halve a player's life total. Use "r" to specify rounding ("u" or "d"). Default is "d".

                    CRITICAL RULES:
                    1. If the user says "I", "me", or "my", target "$speakerName".
                    2. If the user says "each opponent" or "everybody" (meaning opponents), use "opp".
                    3. For "drn", set "v" to the PER-TARGET damage. The app calculates the speaker's total gain.
                    4. For "hlv", do NOT calculate the number. The app does the math. Just set "r".
                    5. For "set", put the exact life total in "v".
                    6. For "swp", put both player names in "t". No "v" needed.
                    7. For "v", ALWAYS output a reasonable integer (e.g. 1, 2, 40). NEVER output massive numbers. If a word like "two" is used, convert it to the digit 2.

                    EXAMPLES:

                    User: "I take 5 damage"
                    Output: {"a":[{"t":["$speakerName"],"op":"dmg","v":5}]}

                    User: "I pay 3 life"
                    Output: {"a":[{"t":["$speakerName"],"op":"dmg","v":3}]}

                    User: "Sarah takes 3"
                    Output: {"a":[{"t":["Sarah"],"op":"dmg","v":3}]}

                    User: "I gain 4 life"
                    Output: {"a":[{"t":["$speakerName"],"op":"hl","v":4}]}

                    User: "Each opponent loses 2 life"
                    Output: {"a":[{"t":["opp"],"op":"dmg","v":2}]}

                    User: "Each opponent loses 1 life and I gain 1 life for each life lost that way"
                    Output: {"a":[{"t":["opp"],"op":"drn","v":1}]}

                    User: "I drain each opponent for 3"
                    Output: {"a":[{"t":["opp"],"op":"drn","v":3}]}

                    User: "I lose half my life rounded down"
                    Output: {"a":[{"t":["$speakerName"],"op":"hlv","r":"d"}]}

                    User: "John loses half his life rounded up"
                    Output: {"a":[{"t":["John"],"op":"hlv","r":"u"}]}

                    User: "My life total becomes 40"
                    Output: {"a":[{"t":["$speakerName"],"op":"set","v":40}]}

                    User: "Set Mike's life to 10"
                    Output: {"a":[{"t":["Mike"],"op":"set","v":10}]}

                    User: "Set everyone's life to two"
                    Output: {"a":[{"t":["all"],"op":"set","v":2}]}

                    User: "I swap life totals with Sarah"
                    Output: {"a":[{"t":["$speakerName","Sarah"],"op":"swp"}]}
                """.trimIndent()
                
                val baseRequest = generateContentRequest(
                    SystemInstruction(systemPrompt), 
                    TextPart(text)
                ) { }

                val typedRequest = generateTypedContentRequest(
                    generateContentRequest = baseRequest,
                    outputClass = GameTurn::class,
                    includeSchemaInPrompt = true
                )

                val response = generativeModel.generateContent(typedRequest)
                val turn = response.candidates.firstOrNull()?.response as? GameTurn
                
                if (turn != null && turn.a.isNotEmpty()) {
                    processIntent(GameIntent.ApplyExtractedTurn(turn, text, speakerName))
                } else {
                    processIntent(GameIntent.ShowError("Received an empty or malformed response."))
                }
                }
                
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                Log.e(TAG, "Model timed out after 15s", e)
                processIntent(GameIntent.ShowError("Model timed out. Try a simpler phrase."))
            } catch (e: Exception) {
                e.printStackTrace()
                Log.e(TAG, "Model error: ${e.message}", e)
                processIntent(GameIntent.ShowError("Model Error: ${e.message}"))
            }
        }
    }

    // ── Alias resolution ────────────────────────────────────────────────
    private fun resolveTargets(
        aliases: List<String>,
        speakerName: String,
        allPlayers: List<Player>
    ): List<String> {
        return when {
            aliases.any { it.equals("all", ignoreCase = true) } ->
                allPlayers.map { it.name }
            aliases.any { it.equals("opp", ignoreCase = true) } ->
                allPlayers.filter { !it.name.equals(speakerName, ignoreCase = true) }.map { it.name }
            else -> aliases
        }
    }

    // ── Human-readable log for the debug panel ──────────────────────────
    private fun humanReadableOp(op: String): String = when (op.lowercase()) {
        "dmg" -> "Damage"
        "hl"  -> "Heal"
        "drn" -> "Drain"
        "set" -> "Set"
        "swp" -> "Swap"
        "hlv" -> "Halve"
        else  -> op
    }

    private fun formatLog(turn: GameTurn, originalText: String, speakerName: String): String {
        val sb = StringBuilder()
        sb.appendLine("Speaker: $speakerName")
        sb.appendLine("Said: \"$originalText\"")
        sb.appendLine("Actions:")
        for (action in turn.a) {
            val targets = action.t.joinToString(", ")
            val op = humanReadableOp(action.op)
            val value = action.v?.toString() ?: "-"
            val rounding = action.r?.let { if (it == "u") " (round up)" else " (round down)" } ?: ""
            sb.appendLine("  $op → [$targets] v=$value$rounding")
        }
        return sb.toString().trimEnd()
    }

    // ── State reducer ───────────────────────────────────────────────────
    private fun applyTurn(turn: GameTurn, originalText: String, speakerName: String) {
        val logString = formatLog(turn, originalText, speakerName)
        Log.d(TAG, logString)
        stateHistory.addLast(_state.value)

        _state.update { currentState ->
            var players = currentState.players
            
            for (action in turn.a) {
                val targets = resolveTargets(action.t, speakerName, players)
                val amount = action.v ?: 0

                when (action.op.lowercase()) {
                    "dmg" -> {
                        players = players.map { p ->
                            if (targets.any { it.equals(p.name, ignoreCase = true) })
                                p.copy(life = p.life - amount)
                            else p
                        }
                    }
                    "hl" -> {
                        players = players.map { p ->
                            if (targets.any { it.equals(p.name, ignoreCase = true) })
                                p.copy(life = p.life + amount)
                            else p
                        }
                    }
                    "drn" -> {
                        // Step 1: Damage each target
                        val numHit = players.count { p ->
                            targets.any { it.equals(p.name, ignoreCase = true) }
                        }
                        players = players.map { p ->
                            if (targets.any { it.equals(p.name, ignoreCase = true) })
                                p.copy(life = p.life - amount)
                            else p
                        }
                        // Step 2: Heal the speaker for the total drained
                        val totalGained = numHit * amount
                        players = players.map { p ->
                            if (p.name.equals(speakerName, ignoreCase = true))
                                p.copy(life = p.life + totalGained)
                            else p
                        }
                    }
                    "set" -> {
                        players = players.map { p ->
                            if (targets.any { it.equals(p.name, ignoreCase = true) })
                                p.copy(life = amount)
                            else p
                        }
                    }
                    "swp" -> {
                        if (targets.size == 2) {
                            val playerA = players.firstOrNull { it.name.equals(targets[0], ignoreCase = true) }
                            val playerB = players.firstOrNull { it.name.equals(targets[1], ignoreCase = true) }
                            if (playerA != null && playerB != null) {
                                val lifeA = playerA.life
                                val lifeB = playerB.life
                                players = players.map { p ->
                                    when {
                                        p.name.equals(playerA.name, ignoreCase = true) -> p.copy(life = lifeB)
                                        p.name.equals(playerB.name, ignoreCase = true) -> p.copy(life = lifeA)
                                        else -> p
                                    }
                                }
                            }
                        }
                    }
                    "hlv" -> {
                        val roundUp = action.r?.lowercase() == "u"
                        players = players.map { p ->
                            if (targets.any { it.equals(p.name, ignoreCase = true) }) {
                                val half = p.life / 2.0
                                val newLife = if (roundUp) ceil(half).toInt() else floor(half).toInt()
                                p.copy(life = newLife)
                            } else p
                        }
                    }
                }
            }
            
            currentState.copy(
                players = players,
                isLoading = false,
                errorMessage = null,
                lastLog = logString
            )
        }
    }
}
