package com.example.lifetrackerpoc.poc

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

class RegexCommandParser : CommandParser {

    companion object {
        private val NUMBER_WORDS = mapOf(
            "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4,
            "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9,
            "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14,
            "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19,
            "twenty" to 20, "thirty" to 30, "forty" to 40
        )
    }

    override fun parse(
        text: String,
        speakerName: String,
        players: List<Player>
    ): Flow<CommandParserEvent> = flow {
        val cleanText = text.trim()
        val actions = parseTextToActions(cleanText, speakerName, players)
        
        if (actions.isNotEmpty()) {
            for (action in actions) {
                emit(CommandParserEvent.Action(action))
            }
            emit(CommandParserEvent.Finished("⚡ Regex Match: ${actions.size} action(s)"))
        } else {
            emit(CommandParserEvent.Error("Could not recognize command from \"$cleanText\"."))
        }
    }

    fun parseTextToActions(
        text: String,
        speakerName: String,
        players: List<Player>
    ): List<MtgAction> {
        val actions = mutableListOf<MtgAction>()
        val trimmed = text.trim().trimEnd('.', '!', '?', ',')

        // 1. Poison counters: e.g. "Chris has 3 poison counters", "Give Mike 2 poison", "I take 2 poison"
        val poisonPattern1 = Regex(
            """(?<target>I|me|[a-zA-Z0-9]+)\s+(?:has?|have|takes?|gets?)\s+(?<amount>[a-zA-Z0-9]+)\s+poison(?:\s+counters?)?""",
            RegexOption.IGNORE_CASE
        )
        val poisonPattern2 = Regex(
            """(?:give|add)\s+(?<target>me|[a-zA-Z0-9]+)\s+(?<amount>[a-zA-Z0-9]+)\s+poison(?:\s+counters?)?""",
            RegexOption.IGNORE_CASE
        )
        val poisonPattern3 = Regex(
            """(?<amount>[a-zA-Z0-9]+)\s+poison(?:\s+counters?)?\s+(?:to\s+)?(?<target>me|[a-zA-Z0-9]+)""",
            RegexOption.IGNORE_CASE
        )

        for (pattern in listOf(poisonPattern1, poisonPattern2, poisonPattern3)) {
            val match = pattern.find(trimmed)
            if (match != null) {
                val targetStr = match.groups["target"]?.value.orEmpty()
                val amountStr = match.groups["amount"]?.value.orEmpty()
                val amount = parseNumber(amountStr) ?: 1
                val target = resolveTarget(targetStr, speakerName, players)
                actions.add(MtgAction.AddPoison(target, amount))
                return actions
            }
        }

        // 2. Commander damage:
        // - "Sarah takes 4 commander damage from me"
        // - "4 commander damage to Sarah from me"
        // - "John's commander hits me for 10" / "John's commander deals 10 to me"
        // - "John hits me for 10 commander damage"
        // - "I take 10 commander damage from John"
        // - "I hit Sarah for 4 commander damage"
        val cmdPattern1 = Regex(
            """(?<target>I|me|[a-zA-Z0-9]+)\s+takes?\s+(?<amount>[a-zA-Z0-9]+)\s+commander\s+damage(?:\s+from\s+(?<source>me|my|[a-zA-Z0-9]+))?""",
            RegexOption.IGNORE_CASE
        )
        val cmdPattern2 = Regex(
            """(?<amount>[a-zA-Z0-9]+)\s+commander\s+damage\s+(?:to\s+)?(?<target>I|me|[a-zA-Z0-9]+)(?:\s+from\s+(?<source>me|my|[a-zA-Z0-9]+))?""",
            RegexOption.IGNORE_CASE
        )
        val cmdPattern3 = Regex(
            """(?<source>[a-zA-Z0-9]+)(?:'s)?\s+commander\s+(?:hits?|deals?)\s+(?<target>me|I|[a-zA-Z0-9]+)(?:\s+for|\s+deals)?\s+(?<amount>[a-zA-Z0-9]+)(?:\s+damage)?""",
            RegexOption.IGNORE_CASE
        )
        val cmdPattern3b = Regex(
            """(?<source>[a-zA-Z0-9]+)(?:'s)?\s+commander\s+(?:hits?|deals?)\s+(?<amount>[a-zA-Z0-9]+)(?:\s+damage)?\s+to\s+(?<target>me|I|[a-zA-Z0-9]+)""",
            RegexOption.IGNORE_CASE
        )
        val cmdPattern4 = Regex(
            """(?<source>[a-zA-Z0-9]+)\s+hits?\s+(?<target>me|I|[a-zA-Z0-9]+)\s+for\s+(?<amount>[a-zA-Z0-9]+)\s+commander\s+damage""",
            RegexOption.IGNORE_CASE
        )
        val cmdPattern5 = Regex(
            """(?<target>I|me|[a-zA-Z0-9]+)\s+takes?\s+(?<amount>[a-zA-Z0-9]+)(?:\s+damage)?\s+from\s+(?<source>[a-zA-Z0-9]+)(?:'s)?\s+commander""",
            RegexOption.IGNORE_CASE
        )
        val cmdPattern6 = Regex(
            """(?<source>[a-zA-Z0-9]+)\s+deals?\s+(?<amount>[a-zA-Z0-9]+)\s+commander\s+damage\s+to\s+(?<target>me|I|[a-zA-Z0-9]+)""",
            RegexOption.IGNORE_CASE
        )
        for (pattern in listOf(cmdPattern1, cmdPattern2, cmdPattern3, cmdPattern3b, cmdPattern4, cmdPattern5, cmdPattern6)) {
            val match = pattern.find(trimmed)
            if (match != null) {
                val targetStr = match.groups["target"]?.value.orEmpty()
                val sourceStr = match.groups["source"]?.value
                val amountStr = match.groups["amount"]?.value.orEmpty()
                val amount = parseNumber(amountStr) ?: 1

                val targetPlayer = resolvePlayer(targetStr, speakerName, players)
                val sourcePlayer = if (!sourceStr.isNullOrBlank()) {
                    resolvePlayer(sourceStr, speakerName, players)
                } else {
                    players.firstOrNull { it.name.equals(speakerName, ignoreCase = true) }
                }

                if (targetPlayer != null && sourcePlayer != null) {
                    actions.add(MtgAction.AddCommanderDamage(sourcePlayer.id, targetPlayer.id, amount))
                    return actions
                }
            }
        }

        // 3. Halve life: "Halve my life", "Halve Sarah's life", "Halve everyone's life", "each opponent loses half their life"
        val halvePattern1 = Regex(
            """halve\s+(?<target>everyone's?|all|my|me|each opponent's?|all opponents?'?|opponents?'?|[a-zA-Z0-9]+(?:'s)?)(\s+life)?""",
            RegexOption.IGNORE_CASE
        )
        val halvePattern2 = Regex(
            """(?<target>I|everyone|each opponent|all opponents|opponents|[a-zA-Z0-9]+)\s+(?:takes?|loses?)\s+half\s+(?:of\s+)?(?:their|his|her|my)?\s*life""",
            RegexOption.IGNORE_CASE
        )
        for (pattern in listOf(halvePattern1, halvePattern2)) {
            val match = pattern.find(trimmed)
            if (match != null) {
                val targetStr = match.groups["target"]?.value.orEmpty()
                actions.add(MtgAction.HalveLife(resolveTarget(targetStr, speakerName, players)))
                return actions
            }
        }

        // 4. Double life: "Double my life", "Double Sarah's life", "Sarah doubles her life"
        val doublePattern1 = Regex(
            """double\s+(?<target>everyone's?|all|my|me|each opponent's?|all opponents?'?|opponents?'?|[a-zA-Z0-9]+(?:'s)?)(\s+life)?""",
            RegexOption.IGNORE_CASE
        )
        val doublePattern2 = Regex(
            """(?<target>I|everyone|each opponent|all opponents|opponents|[a-zA-Z0-9]+)\s+doubles?\s+(?:their|his|her|my)?\s*life""",
            RegexOption.IGNORE_CASE
        )
        for (pattern in listOf(doublePattern1, doublePattern2)) {
            val match = pattern.find(trimmed)
            if (match != null) {
                val targetStr = match.groups["target"]?.value.orEmpty()
                actions.add(MtgAction.DoubleLife(resolveTarget(targetStr, speakerName, players)))
                return actions
            }
        }

        // 5. Set life: "Set everyone's life to 2", "Set my life to 20", "Chris is at 15 life"
        val setPattern1 = Regex(
            """set\s+(?<target>everyone's?|all|my|me|[a-zA-Z0-9]+(?:'s)?)\s+(?:life\s+)?(?:to\s+)?(?<amount>[a-zA-Z0-9]+)""",
            RegexOption.IGNORE_CASE
        )
        val setPattern2 = Regex(
            """(?<target>I am|I'm|[a-zA-Z0-9]+)\s+(?:is\s+)?at\s+(?<amount>[a-zA-Z0-9]+)(\s+life)?""",
            RegexOption.IGNORE_CASE
        )
        for (pattern in listOf(setPattern1, setPattern2)) {
            val match = pattern.find(trimmed)
            if (match != null) {
                val targetStr = match.groups["target"]?.value.orEmpty()
                val amountStr = match.groups["amount"]?.value.orEmpty()
                val amount = parseNumber(amountStr)
                if (amount != null) {
                    actions.add(MtgAction.SetLife(resolveTarget(targetStr, speakerName, players), amount))
                    return actions
                }
            }
        }

        // 6. Life Gain: "I gain 5 life", "Sarah gains 3 life", "Plus 4 life to Chris"
        val gainPattern1 = Regex(
            """(?<target>I|everyone|all opponents|opponents|[a-zA-Z0-9]+)\s+(?:gains?)\s+(?<amount>[a-zA-Z0-9]+)(\s+life)?""",
            RegexOption.IGNORE_CASE
        )
        val gainPattern2 = Regex(
            """plus\s+(?<amount>[a-zA-Z0-9]+)\s+(?:life\s+)?(?:to\s+)?(?<target>me|I|[a-zA-Z0-9]+)""",
            RegexOption.IGNORE_CASE
        )
        for (pattern in listOf(gainPattern1, gainPattern2)) {
            val match = pattern.find(trimmed)
            if (match != null) {
                val targetStr = match.groups["target"]?.value.orEmpty()
                val amountStr = match.groups["amount"]?.value.orEmpty()
                val amount = parseNumber(amountStr)
                if (amount != null) {
                    actions.add(MtgAction.ModifyLife(resolveTarget(targetStr, speakerName, players), amount))
                    return actions
                }
            }
        }

        // 7. Damage / Life Loss:
        // "I take 3 damage", "Sarah takes 4 damage", "Each opponent loses 1", "Everyone loses 2 life"
        // "Hit Sarah for 3", "Deal 3 damage to Sarah"
        val dmgPattern1 = Regex(
            """(?<target>I|everyone|each opponent|all opponents|opponents|[a-zA-Z0-9]+)\s+(?:takes?|loses?)\s+(?<amount>[a-zA-Z0-9]+)(\s+(?:damage|life))?""",
            RegexOption.IGNORE_CASE
        )
        val dmgPattern2 = Regex(
            """hit\s+(?<target>everyone|each opponent|all opponents|opponents|[a-zA-Z0-9]+)\s+for\s+(?<amount>[a-zA-Z0-9]+)""",
            RegexOption.IGNORE_CASE
        )
        val dmgPattern3 = Regex(
            """(?:hit|deal)\s+(?<amount>[a-zA-Z0-9]+)\s+(?:damage\s+to\s+)?(?<target>everyone|each opponent|all opponents|opponents|[a-zA-Z0-9]+)""",
            RegexOption.IGNORE_CASE
        )
        for (pattern in listOf(dmgPattern1, dmgPattern2, dmgPattern3)) {
            val match = pattern.find(trimmed)
            if (match != null) {
                val targetStr = match.groups["target"]?.value.orEmpty()
                val amountStr = match.groups["amount"]?.value.orEmpty()
                val amount = parseNumber(amountStr)
                if (amount != null) {
                    actions.add(MtgAction.ModifyLife(resolveTarget(targetStr, speakerName, players), -amount))
                    return actions
                }
            }
        }

        return actions
    }

    private fun parseNumber(raw: String): Int? {
        val clean = raw.trim().lowercase()
        clean.toIntOrNull()?.let { return it }
        return NUMBER_WORDS[clean]
    }

    private fun resolveTarget(raw: String, speakerName: String, players: List<Player>): Target {
        val clean = raw.trim().lowercase().removeSuffix("'s").removeSuffix("s'")
        return when (clean) {
            "i", "me", "my", "myself", "i am", "i'm" -> Target.Self
            "everyone", "all", "everybody", "each player" -> Target.All
            "opponents", "opponent", "each opponent", "all opponents", "my opponents" -> Target.Opponents
            else -> {
                val byName = players.firstOrNull { it.name.equals(clean, ignoreCase = true) }
                if (byName != null) {
                    Target.SpecificPlayer(byName.id, byName.name)
                } else {
                    // Check index P1..Pn
                    val pMatch = Regex("""P(\d+)""", RegexOption.IGNORE_CASE).matchEntire(clean)
                    if (pMatch != null) {
                        val idx = pMatch.groupValues[1].toIntOrNull()?.minus(1) ?: -1
                        if (idx in players.indices) {
                            val p = players[idx]
                            return Target.SpecificPlayer(p.id, p.name)
                        }
                    }
                    Target.Self
                }
            }
        }
    }

    private fun resolvePlayer(raw: String, speakerName: String, players: List<Player>): Player? {
        val clean = raw.trim().lowercase().removeSuffix("'s")
        if (clean in listOf("i", "me", "my", "myself")) {
            return players.firstOrNull { it.name.equals(speakerName, ignoreCase = true) }
        }
        val pMatch = Regex("""P(\d+)""", RegexOption.IGNORE_CASE).matchEntire(clean)
        if (pMatch != null) {
            val idx = pMatch.groupValues[1].toIntOrNull()?.minus(1) ?: -1
            if (idx in players.indices) return players[idx]
        }
        return players.firstOrNull { it.name.equals(clean, ignoreCase = true) }
    }
}
