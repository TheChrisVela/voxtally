package email.vela.voxtally.poc

import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AdaptiveCommandParserTest {

    private lateinit var players: List<Player>

    @Before
    fun setup() {
        players = listOf(
            Player(id = "p1-id", name = "Chris", life = 40),
            Player(id = "p2-id", name = "Sarah", life = 40),
            Player(id = "p3-id", name = "Mike", life = 40),
            Player(id = "p4-id", name = "John", life = 40)
        )
    }

    @Test
    fun testNanoSuccessEmitsNanoResult() = runTest {
        val fakeNano = object : CommandParser {
            override fun parse(text: String, speakerName: String, players: List<Player>) = flow {
                emit(CommandParserEvent.Action(MtgAction.ModifyLife(Target.Self, -5)))
                emit(CommandParserEvent.Finished("DMG|S|5"))
            }
        }

        val adaptiveParser = AdaptiveCommandParser(llmParserProvider = { fakeNano })
        val events = adaptiveParser.parse("I lose 5 life", "Chris", players).toList()

        assertEquals(2, events.size)
        assertTrue(events[0] is CommandParserEvent.Action)
        val action = (events[0] as CommandParserEvent.Action).action as MtgAction.ModifyLife
        assertEquals(-5, action.amount)

        assertTrue(events[1] is CommandParserEvent.Finished)
        assertEquals("DMG|S|5", (events[1] as CommandParserEvent.Finished).rawDetails)
    }

    @Test
    fun testFallbackToRegexWhenNanoFailsWithModelError() = runTest {
        val failingNano = object : CommandParser {
            override fun parse(text: String, speakerName: String, players: List<Player>) = flow {
                emit(CommandParserEvent.Error("Model Error: 606 AICore feature not found on device"))
            }
        }

        val adaptiveParser = AdaptiveCommandParser(llmParserProvider = { failingNano })
        val events = adaptiveParser.parse("Chris takes 3 damage", "Sarah", players).toList()

        // Should gracefully fall back to regex parser
        assertEquals(2, events.size)
        assertTrue(events[0] is CommandParserEvent.Action)
        val action = (events[0] as CommandParserEvent.Action).action as MtgAction.ModifyLife
        assertEquals(-3, action.amount)
        assertEquals("Chris", (action.target as Target.SpecificPlayer).name)

        assertTrue(events[1] is CommandParserEvent.Finished)
        assertTrue((events[1] as CommandParserEvent.Finished).rawDetails.contains("Fallback: Regex"))
    }

    @Test
    fun testFallbackToRegexWhenNanoThrowsException() = runTest {
        val throwingNano = object : CommandParser {
            override fun parse(text: String, speakerName: String, players: List<Player>) = flow<CommandParserEvent> {
                throw RuntimeException("AICore service disconnected")
            }
        }

        val adaptiveParser = AdaptiveCommandParser(llmParserProvider = { throwingNano })
        val events = adaptiveParser.parse("Sarah gains 4 life", "Chris", players).toList()

        assertEquals(2, events.size)
        assertTrue(events[0] is CommandParserEvent.Action)
        val action = (events[0] as CommandParserEvent.Action).action as MtgAction.ModifyLife
        assertEquals(4, action.amount)

        assertTrue(events[1] is CommandParserEvent.Finished)
        assertTrue((events[1] as CommandParserEvent.Finished).rawDetails.contains("Fallback: Regex"))
    }

    @Test
    fun testFallbackWhenNanoProducesZeroActions() = runTest {
        val emptyNano = object : CommandParser {
            override fun parse(text: String, speakerName: String, players: List<Player>) = flow {
                emit(CommandParserEvent.Finished(""))
            }
        }

        val adaptiveParser = AdaptiveCommandParser(llmParserProvider = { emptyNano })
        val events = adaptiveParser.parse("give Mike 2 poison", "Chris", players).toList()

        assertEquals(2, events.size)
        assertTrue(events[0] is CommandParserEvent.Action)
        val action = (events[0] as CommandParserEvent.Action).action as MtgAction.AddPoison
        assertEquals(2, action.amount)

        assertTrue(events[1] is CommandParserEvent.Finished)
        assertTrue((events[1] as CommandParserEvent.Finished).rawDetails.contains("Fallback: Regex"))
    }

    @Test
    fun testBothNanoAndRegexFailEmitsError() = runTest {
        val failingNano = object : CommandParser {
            override fun parse(text: String, speakerName: String, players: List<Player>) = flow {
                emit(CommandParserEvent.Error("Model Error: unable to process"))
            }
        }

        val adaptiveParser = AdaptiveCommandParser(llmParserProvider = { failingNano })
        val events = adaptiveParser.parse("gibberish not matching any regex or card", "Chris", players).toList()

        assertEquals(1, events.size)
        assertTrue(events[0] is CommandParserEvent.Error)
        assertEquals("Model Error: unable to process", (events[0] as CommandParserEvent.Error).message)
    }
}
