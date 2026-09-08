package com.example.lifetrackerpoc.poc

import kotlinx.coroutines.flow.Flow

sealed interface CommandParserEvent {
    data class Action(val action: MtgAction) : CommandParserEvent
    data class Finished(val rawDetails: String) : CommandParserEvent
    data class Error(val message: String) : CommandParserEvent
}

interface CommandParser {
    fun parse(
        text: String,
        speakerName: String,
        players: List<Player>
    ): Flow<CommandParserEvent>
}
