package com.example.lifetrackerpoc.poc

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.TimeoutCancellationException
import java.util.UUID
import kotlin.math.floor

// ML Kit imports
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.SystemInstruction
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest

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
            is GameIntent.ApplyAction -> applyAction(intent.action, _state.value.players.firstOrNull()?.name ?: "")
            is GameIntent.FinishStream -> {
                _state.update { it.copy(isLoading = false) }
            }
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
        // Save undo snapshot before applying stream actions
        stateHistory.addLast(_state.value)

        viewModelScope.launch {
            try {
                withTimeout(15_000L) {
                    val currentPlayers = _state.value.players
                    val playerMappings = currentPlayers.mapIndexed { idx, p -> "P${idx + 1}=${p.name}" }.joinToString(", ")
                    
                    val systemPrompt = """
                        Parse MTG commands into DSL: ACT|TGT|VAL
                        Actions: DMG, GN, HLV, DBL, PSN, CMD
                        Targets: S(Self), P1..Pn, OPP, ALL
                        Speaker is S ($speakerName). Players: $playerMappings.
                        Examples:
                        "I take 3 damage" -> DMG|S|3
                        "I gain 5 life" -> GN|S|5
                        "Halve my life" -> HLV|S
                        "Double Sarah's life" -> DBL|P2
                        "Give Mike 2 poison" -> PSN|P3|2
                        "Sarah takes 4 commander damage from me" -> CMD|P2|4
                        "Each opponent loses 1" -> DMG|OPP|1
                    """.trimIndent()

                    val baseRequest = generateContentRequest(
                        SystemInstruction(systemPrompt), 
                        TextPart(text)
                    ) { }

                    val parser = DslStreamParser(currentPlayers, speakerName)
                    val rawDslBuilder = StringBuilder()
                    val actionsAccumulator = mutableListOf<MtgAction>()

                    generativeModel.generateContentStream(baseRequest)
                        .collect { chunk ->
                            val chunkText = chunk.candidates.firstOrNull()?.text.orEmpty()
                            if (chunkText.isNotEmpty()) {
                                rawDslBuilder.append(chunkText)
                                val newActions = parser.processChunk(chunkText)
                                for (action in newActions) {
                                    actionsAccumulator.add(action)
                                    applyAction(action, speakerName)
                                }
                            }
                        }

                    // Flush any remaining completed token
                    val finalActions = parser.finish()
                    for (action in finalActions) {
                        actionsAccumulator.add(action)
                        applyAction(action, speakerName)
                    }

                    val fullDsl = rawDslBuilder.toString().trim()
                    if (actionsAccumulator.isNotEmpty()) {
                        val logText = formatLog(actionsAccumulator, fullDsl, text, speakerName)
                        Log.d(TAG, logText)
                        _state.update { it.copy(isLoading = false, lastLog = logText) }
                    } else {
                        // Revert undo snapshot since no action was taken
                        if (stateHistory.isNotEmpty()) stateHistory.removeLast()
                        processIntent(GameIntent.ShowError("Could not recognize command from \"$text\"."))
                    }
                }
            } catch (e: TimeoutCancellationException) {
                if (stateHistory.isNotEmpty()) stateHistory.removeLast()
                Log.e(TAG, "Model timed out after 15s", e)
                processIntent(GameIntent.ShowError("Model timed out. Try a simpler phrase."))
            } catch (e: Exception) {
                if (stateHistory.isNotEmpty()) stateHistory.removeLast()
                e.printStackTrace()
                Log.e(TAG, "Model error: ${e.message}", e)
                processIntent(GameIntent.ShowError("Model Error: ${e.message}"))
            }
        }
    }

    private fun isPlayerTargeted(
        player: Player,
        target: Target,
        speakerName: String,
        allPlayers: List<Player>
    ): Boolean {
        return when (target) {
            is Target.Self -> player.name.equals(speakerName, ignoreCase = true)
            is Target.Opponents -> !player.name.equals(speakerName, ignoreCase = true)
            is Target.All -> true
            is Target.SpecificPlayer -> player.id == target.id || player.name.equals(target.name, ignoreCase = true)
        }
    }

    private fun applyAction(action: MtgAction, speakerName: String) {
        _state.update { currentState ->
            val updatedPlayers = currentState.players.map { p ->
                val targeted = when (action) {
                    is MtgAction.ModifyLife -> isPlayerTargeted(p, action.target, speakerName, currentState.players)
                    is MtgAction.HalveLife -> isPlayerTargeted(p, action.target, speakerName, currentState.players)
                    is MtgAction.DoubleLife -> isPlayerTargeted(p, action.target, speakerName, currentState.players)
                    is MtgAction.AddPoison -> isPlayerTargeted(p, action.target, speakerName, currentState.players)
                    is MtgAction.AddCommanderDamage -> p.id == action.targetId
                }

                if (!targeted) {
                    p
                } else {
                    when (action) {
                        is MtgAction.ModifyLife -> p.copy(life = p.life + action.amount)
                        is MtgAction.HalveLife -> p.copy(life = floor(p.life / 2.0).toInt())
                        is MtgAction.DoubleLife -> p.copy(life = p.life * 2)
                        is MtgAction.AddPoison -> p.copy(poison = p.poison + action.amount)
                        is MtgAction.AddCommanderDamage -> {
                            val currentDmg = p.commanderDamage[action.sourceId] ?: 0
                            val updatedMap = p.commanderDamage + (action.sourceId to (currentDmg + action.amount))
                            p.copy(
                                life = p.life - action.amount,
                                commanderDamage = updatedMap
                            )
                        }
                    }
                }
            }
            currentState.copy(players = updatedPlayers)
        }
    }

    private fun formatLog(
        actions: List<MtgAction>,
        rawDsl: String,
        spokenText: String,
        speakerName: String
    ): String {
        val sb = StringBuilder()
        sb.appendLine("Speaker: $speakerName")
        sb.appendLine("Said: \"$spokenText\"")
        sb.appendLine("Raw DSL: $rawDsl")
        sb.appendLine("Actions:")
        for (action in actions) {
            val line = when (action) {
                is MtgAction.ModifyLife -> {
                    val label = if (action.amount >= 0) "Gain" else "Damage"
                    val amt = kotlin.math.abs(action.amount)
                    val tgt = describeTarget(action.target, speakerName)
                    "  $label $amt -> [$tgt]"
                }
                is MtgAction.HalveLife -> {
                    val tgt = describeTarget(action.target, speakerName)
                    "  Halve life -> [$tgt]"
                }
                is MtgAction.DoubleLife -> {
                    val tgt = describeTarget(action.target, speakerName)
                    "  Double life -> [$tgt]"
                }
                is MtgAction.AddPoison -> {
                    val tgt = describeTarget(action.target, speakerName)
                    "  Add ${action.amount} poison -> [$tgt]"
                }
                is MtgAction.AddCommanderDamage -> {
                    val src = _state.value.players.firstOrNull { it.id == action.sourceId }?.name ?: "Unknown"
                    val tgt = _state.value.players.firstOrNull { it.id == action.targetId }?.name ?: "Unknown"
                    "  Commander damage ($src deals ${action.amount} to $tgt)"
                }
            }
            sb.appendLine(line)
        }
        return sb.toString().trimEnd()
    }

    private fun describeTarget(target: Target, speakerName: String): String {
        return when (target) {
            is Target.Self -> speakerName
            is Target.Opponents -> "Opponents"
            is Target.All -> "All"
            is Target.SpecificPlayer -> target.name
        }
    }
}

