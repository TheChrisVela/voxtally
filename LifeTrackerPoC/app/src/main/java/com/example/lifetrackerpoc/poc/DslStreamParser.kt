package com.example.lifetrackerpoc.poc

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.math.abs

class DslStreamParser(
    private val players: List<Player>,
    private val speakerName: String
) {
    private val buffer = StringBuilder()
    private val speakerPlayer = players.firstOrNull { it.name.equals(speakerName, ignoreCase = true) }
        ?: players.firstOrNull()

    companion object {
        private val COMMAND_PATTERN = Regex(
            """(?:C:)?([A-Z]{2,4})\|(?:T:)?([A-Z0-9:>_\-]+)(?:\|(?:V:)?(-?\d+))?""",
            RegexOption.IGNORE_CASE
        )
    }

    /**
     * Consumes an incoming chunk of text and returns any newly parsed MtgActions.
     */
    fun processChunk(chunk: String): List<MtgAction> {
        buffer.append(chunk)
        return extractActions(isFinal = false)
    }

    /**
     * Call when the stream is completed to extract any remaining command.
     */
    fun finish(): List<MtgAction> {
        return extractActions(isFinal = true)
    }

    private fun extractActions(isFinal: Boolean): List<MtgAction> {
        val actions = mutableListOf<MtgAction>()
        var searchFromIndex = 0

        while (true) {
            val match = COMMAND_PATTERN.find(buffer, searchFromIndex) ?: break
            val matchEnd = match.range.last + 1

            val actionStr = match.groupValues[1].uppercase()
            val targetStr = match.groupValues[2].uppercase()
            val valStr = match.groupValues.getOrNull(3)?.takeIf { it.isNotEmpty() }

            val requiresValue = actionStr !in setOf("HLV", "DBL")

            // If not final:
            // 1. If match reaches the exact end of buffer, wait for more chunks
            // 2. If match is immediately followed by a pipe '|', the value field is still arriving
            // 3. If the command requires a value and valStr is missing, wait for more chunks
            if (!isFinal) {
                if (matchEnd == buffer.length) {
                    break
                }
                if (buffer.getOrNull(matchEnd) == '|') {
                    break
                }
                if (requiresValue && valStr == null) {
                    break
                }
            }

            val action = parseAction(actionStr, targetStr, valStr)
            if (action != null) {
                actions.add(action)
            }

            searchFromIndex = matchEnd
        }

        if (searchFromIndex > 0) {
            buffer.delete(0, searchFromIndex)
        }

        return actions
    }

    private fun parseAction(act: String, tgtStr: String, valStr: String?): MtgAction? {
        val value = valStr?.toIntOrNull() ?: 0
        val target = resolveTarget(tgtStr)

        return when (act) {
            "DMG" -> {
                val amount = -abs(if (value != 0) value else 1)
                MtgAction.ModifyLife(target, amount)
            }
            "GN" -> {
                val amount = abs(if (value != 0) value else 1)
                MtgAction.ModifyLife(target, amount)
            }
            "SET" -> MtgAction.SetLife(target, value)
            "HLV" -> MtgAction.HalveLife(target)
            "DBL" -> MtgAction.DoubleLife(target)
            "PSN" -> {
                val amount = abs(if (value != 0) value else 1)
                MtgAction.AddPoison(target, amount)
            }
            "CMD" -> {
                val (sourcePlayer, targetPlayer) = resolveCommanderTargetPair(tgtStr)
                if (sourcePlayer != null && targetPlayer != null) {
                    val amount = abs(if (value != 0) value else 1)
                    MtgAction.AddCommanderDamage(sourcePlayer.id, targetPlayer.id, amount)
                } else null
            }
            else -> null
        }
    }

    private fun resolveTarget(tgtStr: String): Target {
        return when (tgtStr) {
            "S", "SELF" -> Target.Self
            "OPP", "OPPONENTS" -> Target.Opponents
            "ALL" -> Target.All
            else -> {
                val pIndexMatch = Regex("""P(\d+)""", RegexOption.IGNORE_CASE).matchEntire(tgtStr)
                if (pIndexMatch != null) {
                    val index = pIndexMatch.groupValues[1].toIntOrNull()?.minus(1) ?: -1
                    if (index in players.indices) {
                        val p = players[index]
                        return Target.SpecificPlayer(p.id, p.name)
                    }
                }
                val byName = players.firstOrNull { it.name.equals(tgtStr, ignoreCase = true) }
                if (byName != null) {
                    Target.SpecificPlayer(byName.id, byName.name)
                } else {
                    Target.Self
                }
            }
        }
    }

    private fun resolveCommanderTargetPair(tgtStr: String): Pair<Player?, Player?> {
        return when {
            tgtStr.contains("->") -> {
                val parts = tgtStr.split("->")
                Pair(resolvePlayer(parts[0]), resolvePlayer(parts[1]))
            }
            tgtStr.contains(">") -> {
                val parts = tgtStr.split(">")
                Pair(resolvePlayer(parts[0]), resolvePlayer(parts[1]))
            }
            tgtStr.contains(":") -> {
                val parts = tgtStr.split(":")
                Pair(resolvePlayer(parts[0]), resolvePlayer(parts[1]))
            }
            else -> {
                Pair(speakerPlayer, resolvePlayer(tgtStr))
            }
        }
    }

    private fun resolvePlayer(str: String): Player? {
        val clean = str.trim()
        if (clean.equals("S", ignoreCase = true) || clean.equals("SELF", ignoreCase = true)) {
            return speakerPlayer
        }
        val pMatch = Regex("""P(\d+)""", RegexOption.IGNORE_CASE).matchEntire(clean)
        if (pMatch != null) {
            val idx = pMatch.groupValues[1].toIntOrNull()?.minus(1) ?: -1
            if (idx in players.indices) return players[idx]
        }
        return players.firstOrNull { it.name.equals(clean, ignoreCase = true) }
    }
}

/**
 * Flow transformation extension that converts raw text stream chunks into MtgAction events.
 */
fun Flow<String>.parseDslStream(
    players: List<Player>,
    speakerName: String
): Flow<MtgAction> = flow {
    val parser = DslStreamParser(players, speakerName)
    collect { chunk ->
        for (action in parser.processChunk(chunk)) {
            emit(action)
        }
    }
    for (action in parser.finish()) {
        emit(action)
    }
}
