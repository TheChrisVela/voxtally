package com.example.lifetrackerpoc.poc

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HybridCommandParserTest {

    private lateinit var players: List<Player>
    private lateinit var hybridParser: HybridCommandParser

    @Before
    fun setup() {
        players = listOf(
            Player(id = "p1-id", name = "Chris", life = 40),
            Player(id = "p2-id", name = "Sarah", life = 40),
            Player(id = "p3-id", name = "Mike", life = 40),
            Player(id = "p4-id", name = "John", life = 40)
        )
        hybridParser = HybridCommandParser()
    }

    @Test
    fun testFastPathRegexMatchEmitsImmediately() = runTest {
        val events = hybridParser.parse("each opponent loses half their life", "John", players).toList()

        // Fast path should emit Action and Finished with "⚡ Fast Path (Regex)"
        assertEquals(2, events.size)
        assertTrue(events[0] is CommandParserEvent.Action)
        val action = (events[0] as CommandParserEvent.Action).action as MtgAction.HalveLife
        assertEquals(Target.Opponents, action.target)

        assertTrue(events[1] is CommandParserEvent.Finished)
        val finished = events[1] as CommandParserEvent.Finished
        assertTrue(finished.rawDetails.contains("Fast Path (Regex)"))
    }

    @Test
    fun testPoisonFastPath() = runTest {
        val events = hybridParser.parse("Chris has three poison counters", "Sarah", players).toList()

        assertEquals(2, events.size)
        val action = (events[0] as CommandParserEvent.Action).action as MtgAction.AddPoison
        assertTrue(action.target is Target.SpecificPlayer)
        assertEquals("Chris", (action.target as Target.SpecificPlayer).name)
        assertEquals(3, action.amount)

        val finished = events[1] as CommandParserEvent.Finished
        assertTrue(finished.rawDetails.contains("Fast Path"))
    }

    @Test
    fun testFallbackToLlmWhenRegexMisses() = runTest {
        val fakeLlm = object : CommandParser {
            override fun parse(text: String, speakerName: String, players: List<Player>) = kotlinx.coroutines.flow.flow {
                emit(CommandParserEvent.Action(MtgAction.ModifyLife(Target.Self, -10)))
                emit(CommandParserEvent.Finished("DMG|S|10"))
            }
        }
        val parser = HybridCommandParser(llmParserProvider = { fakeLlm })
        val events = parser.parse("some unusual complex MTG phrase", "Chris", players).toList()

        assertEquals(2, events.size)
        assertTrue(events[0] is CommandParserEvent.Action)
        val action = (events[0] as CommandParserEvent.Action).action as MtgAction.ModifyLife
        assertEquals(-10, action.amount)

        assertTrue(events[1] is CommandParserEvent.Finished)
        val finished = events[1] as CommandParserEvent.Finished
        assertTrue(finished.rawDetails.contains("LLM Fallback"))
    }
}
