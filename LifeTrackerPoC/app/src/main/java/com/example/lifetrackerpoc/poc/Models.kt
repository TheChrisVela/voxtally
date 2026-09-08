package com.example.lifetrackerpoc.poc

import com.google.mlkit.genai.schema.annotations.Generable
import kotlinx.serialization.Serializable

data class Player(
    val id: String,
    val name: String,
    val life: Int = 40
)

data class GameState(
    val isSetupPhase: Boolean = true,
    val players: List<Player> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val lastLog: String? = null
)

// Minified schema to stay well within Gemini Nano's 255-token output ceiling.
// Property names are single letters so the JSON keys are ultra-compact.

@Generable
@Serializable
data class GameAction(
    val t: List<String>,  // targets: player names, or aliases "opp" / "all"
    val op: String,       // operation: dmg, hl, drn, set, swp, hlv
    val v: Int?,          // value/amount (nullable — omitted for swaps)
    val r: String?        // rounding: "u" (up), "d" (down), or null
)

@Generable
@Serializable
data class GameTurn(
    val a: List<GameAction>  // actions
)

sealed class GameIntent {
    data class StartGame(val playerNames: List<String>, val startingLife: Int) : GameIntent()
    data class SubmitTextCommand(val text: String, val speakerName: String) : GameIntent()
    data class ApplyExtractedTurn(val turn: GameTurn, val originalText: String, val speakerName: String) : GameIntent()
    data class ShowError(val message: String) : GameIntent()
    data object ClearError : GameIntent()
    
    data object UndoLastAction : GameIntent() 
}
