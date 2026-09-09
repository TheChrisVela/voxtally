package email.vela.voxtally.poc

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

class GameViewModel(
    private val commandParser: CommandParser = CommandParserProvider.create(),
    private val aiCapabilityChecker: AiCapabilityChecker = AiCapabilityProvider.create(),
    private val regexParser: RegexCommandParser = RegexCommandParser()
) : ViewModel() {

    companion object {
        private const val TAG = "GameViewModel"
    }

    private val _state = MutableStateFlow(GameState())
    val state: StateFlow<GameState> = _state.asStateFlow()

    private val stateHistory = ArrayDeque<GameState>()

    init {
        checkAiCapability()
    }

    private fun checkAiCapability() {
        viewModelScope.launch {
            val capability = aiCapabilityChecker.checkStatus()
            Log.d(TAG, "Startup AI capability check: ${capability.status} - ${capability.statusMessage}")
            _state.update { current ->
                current.copy(
                    aiCapability = capability,
                    // If AI is AVAILABLE, default to "With AI" (isDeterministicMode = false)
                    // If AI is DOWNLOADABLE or UNAVAILABLE, default to "No AI" (isDeterministicMode = true)
                    isDeterministicMode = (capability.status != AiModelStatus.AVAILABLE),
                    showStartupDownloadPrompt = (capability.status == AiModelStatus.DOWNLOADABLE)
                )
            }
        }
    }

    private fun startAiModelDownload() {
        viewModelScope.launch {
            _state.update { current ->
                current.copy(
                    showStartupDownloadPrompt = false,
                    aiCapability = current.aiCapability.copy(
                        status = AiModelStatus.DOWNLOADING,
                        statusMessage = "Starting download..."
                    )
                )
            }
            try {
                aiCapabilityChecker.downloadModel().collect { progressState ->
                    _state.update { current ->
                        val wasDownloading = current.aiCapability.status == AiModelStatus.DOWNLOADING
                        val isNowAvailable = progressState.status == AiModelStatus.AVAILABLE
                        current.copy(
                            aiCapability = progressState,
                            showDownloadCompletePrompt = wasDownloading && isNowAvailable
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error downloading model", e)
                _state.update { current ->
                    current.copy(
                        aiCapability = current.aiCapability.copy(
                            status = AiModelStatus.DOWNLOADABLE,
                            statusMessage = "Download failed: ${e.message}"
                        )
                    )
                }
            }
        }
    }

    fun processIntent(intent: GameIntent) {
        when (intent) {
            is GameIntent.StartGame -> {
                val shuffledColors = AVAILABLE_PLAYER_COLORS.shuffled()
                val initialPlayers = intent.playerNames.mapIndexed { index, name ->
                    val colorTheme = shuffledColors[index % shuffledColors.size]
                    Player(
                        id = UUID.randomUUID().toString(),
                        name = name,
                        life = intent.startingLife,
                        colorArgb = colorTheme.primary
                    )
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
            is GameIntent.SetDeterministicMode -> {
                _state.update { it.copy(isDeterministicMode = intent.enabled) }
            }
            is GameIntent.UpdateAiCapability -> {
                _state.update { it.copy(aiCapability = intent.state) }
            }
            is GameIntent.TriggerAiModelDownload -> {
                startAiModelDownload()
            }
            is GameIntent.DismissStartupDownloadPrompt -> {
                _state.update { it.copy(showStartupDownloadPrompt = false) }
            }
            is GameIntent.DismissDownloadCompletePrompt -> {
                _state.update { it.copy(showDownloadCompletePrompt = false) }
            }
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

        val useNoAi = _state.value.isDeterministicMode || _state.value.aiCapability.status != AiModelStatus.AVAILABLE

        viewModelScope.launch {
            try {
                val currentPlayers = _state.value.players

                if (useNoAi) {
                    // "No AI" Mode: Direct deterministic regex execution
                    Log.d(TAG, "\"No AI\" mode active, routing directly to regex parser: \"$text\"")
                    val regexActions = regexParser.parseTextToActions(text, speakerName, currentPlayers)
                    if (regexActions.isNotEmpty()) {
                        for (action in regexActions) {
                            applyAction(action, speakerName)
                        }
                        val logText = formatLog(regexActions, "⚡ No AI (Regex)", text, speakerName)
                        Log.d(TAG, logText)
                        _state.update { it.copy(isLoading = false, lastLog = logText) }
                    } else {
                        if (stateHistory.isNotEmpty()) stateHistory.removeLast()
                        processIntent(GameIntent.ShowError("Could not recognize command from \"$text\"."))
                    }
                    return@launch
                }

                // "With AI" Mode: On-Device Gemini Nano
                Log.d(TAG, "\"With AI\" mode active, routing to commandParser: \"$text\"")
                val actionsAccumulator = mutableListOf<MtgAction>()
                var rawDetails = ""
                var hasError: String? = null

                commandParser.parse(text, speakerName, currentPlayers)
                    .collect { event ->
                        when (event) {
                            is CommandParserEvent.Action -> {
                                actionsAccumulator.add(event.action)
                                applyAction(event.action, speakerName)
                            }
                            is CommandParserEvent.Finished -> {
                                rawDetails = event.rawDetails
                            }
                            is CommandParserEvent.Error -> {
                                hasError = event.message
                            }
                        }
                    }

                if (hasError != null && actionsAccumulator.isEmpty()) {
                    if (stateHistory.isNotEmpty()) stateHistory.removeLast()
                    processIntent(GameIntent.ShowError(hasError ?: "Unknown error"))
                } else if (actionsAccumulator.isNotEmpty()) {
                    val logText = formatLog(actionsAccumulator, rawDetails, text, speakerName)
                    Log.d(TAG, logText)
                    _state.update { it.copy(isLoading = false, lastLog = logText) }
                } else {
                    if (stateHistory.isNotEmpty()) stateHistory.removeLast()
                    processIntent(GameIntent.ShowError("Could not recognize command from \"$text\"."))
                }
            } catch (e: Exception) {
                if (stateHistory.isNotEmpty()) stateHistory.removeLast()
                e.printStackTrace()
                Log.e(TAG, "Parser error: ${e.message}", e)
                processIntent(GameIntent.ShowError("Parser Error: ${e.message}"))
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
                    is MtgAction.SetLife -> isPlayerTargeted(p, action.target, speakerName, currentState.players)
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
                        is MtgAction.SetLife -> p.copy(life = action.amount)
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
                is MtgAction.SetLife -> {
                    val tgt = describeTarget(action.target, speakerName)
                    "  Set life to ${action.amount} -> [$tgt]"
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

