package com.example.lifetrackerpoc.poc

data class Player(
    val id: String,
    val name: String,
    val life: Int = 40,
    val poison: Int = 0,
    val commanderDamage: Map<String, Int> = emptyMap() // sourcePlayerId -> amount
)

data class GameState(
    val isSetupPhase: Boolean = true,
    val players: List<Player> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val lastLog: String? = null
)

sealed interface Target {
    data object Self : Target
    data object Opponents : Target
    data object All : Target
    data class SpecificPlayer(val id: String, val name: String) : Target
}

sealed interface MtgAction {
    data class ModifyLife(val target: Target, val amount: Int) : MtgAction
    data class SetLife(val target: Target, val amount: Int) : MtgAction
    data class HalveLife(val target: Target) : MtgAction
    data class DoubleLife(val target: Target) : MtgAction
    data class AddPoison(val target: Target, val amount: Int) : MtgAction
    data class AddCommanderDamage(val sourceId: String, val targetId: String, val amount: Int) : MtgAction
}

sealed class GameIntent {
    data class StartGame(val playerNames: List<String>, val startingLife: Int) : GameIntent()
    data class SubmitTextCommand(val text: String, val speakerName: String) : GameIntent()
    data class ApplyAction(val action: MtgAction, val rawDsl: String) : GameIntent()
    data class FinishStream(val rawDsl: String, val actionsCount: Int) : GameIntent()
    data class ShowError(val message: String) : GameIntent()
    data object ClearError : GameIntent()
    data object UndoLastAction : GameIntent()
}

