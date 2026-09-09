package email.vela.voxtally.poc

data class PlayerColorTheme(
    val primary: Long,
    val container: Long,
    val onContainer: Long
)

// Vibrant, accessible player colors strictly excluding Toxic Green (reserved for poison)
val AVAILABLE_PLAYER_COLORS = listOf(
    // 1. Electric Blue
    PlayerColorTheme(primary = 0xFF0288D1L, container = 0xFFE1F5FEL, onContainer = 0xFF01579BL),
    // 2. Royal Purple
    PlayerColorTheme(primary = 0xFF7B1FA2L, container = 0xFFF3E5F5L, onContainer = 0xFF4A148CL),
    // 3. Vibrant Orange
    PlayerColorTheme(primary = 0xFFF57C00L, container = 0xFFFFF3E0L, onContainer = 0xFFE65100L),
    // 4. Crimson / Red
    PlayerColorTheme(primary = 0xFFD32F2FL, container = 0xFFFFEBEEL, onContainer = 0xFFB71C1CL),
    // 5. Magenta / Deep Pink
    PlayerColorTheme(primary = 0xFFC2185BL, container = 0xFFFCE4ECL, onContainer = 0xFF880E4FL),
    // 6. Indigo
    PlayerColorTheme(primary = 0xFF303F9FL, container = 0xFFE8EAF6L, onContainer = 0xFF1A237EL),
    // 7. Teal
    PlayerColorTheme(primary = 0xFF00897BL, container = 0xFFE0F2F1L, onContainer = 0xFF004D40L),
    // 8. Amber / Gold
    PlayerColorTheme(primary = 0xFFFFA000L, container = 0xFFFFF8E1L, onContainer = 0xFFFF6F00L)
)

data class Player(
    val id: String,
    val name: String,
    val life: Int = 40,
    val poison: Int = 0,
    val commanderDamage: Map<String, Int> = emptyMap(), // sourcePlayerId -> amount
    val colorArgb: Long = 0xFF0288D1L
)

data class GameState(
    val isSetupPhase: Boolean = true,
    val players: List<Player> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val lastLog: String? = null,
    val aiCapability: AiCapabilityState = AiCapabilityState(),
    val isDeterministicMode: Boolean = true, // true = "No AI", false = "With AI"
    val showStartupDownloadPrompt: Boolean = false,
    val showDownloadCompletePrompt: Boolean = false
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
    data class SetDeterministicMode(val enabled: Boolean) : GameIntent()
    data class UpdateAiCapability(val state: AiCapabilityState) : GameIntent()
    data object TriggerAiModelDownload : GameIntent()
    data object DismissStartupDownloadPrompt : GameIntent()
    data object DismissDownloadCompletePrompt : GameIntent()
}

