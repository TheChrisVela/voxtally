package com.example.lifetrackerpoc.poc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DslStreamParserTest {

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
    fun testDamageSelf() {
        val parser = DslStreamParser(players, "Chris")
        val actions = parser.processChunk("DMG|S|3\n") + parser.finish()

        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.ModifyLife
        assertEquals(Target.Self, action.target)
        assertEquals(-3, action.amount)
    }

    @Test
    fun testGainSelf() {
        val parser = DslStreamParser(players, "Chris")
        val actions = parser.processChunk("GN|S|5\n") + parser.finish()

        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.ModifyLife
        assertEquals(Target.Self, action.target)
        assertEquals(5, action.amount)
    }

    @Test
    fun testHalveLife() {
        val parser = DslStreamParser(players, "Chris")
        val actions = parser.processChunk("HLV|S\n") + parser.finish()

        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.HalveLife
        assertEquals(Target.Self, action.target)
    }

    @Test
    fun testDoubleLifeSpecificPlayer() {
        val parser = DslStreamParser(players, "Chris")
        val actions = parser.processChunk("DBL|P2\n") + parser.finish()

        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.DoubleLife
        assertTrue(action.target is Target.SpecificPlayer)
        assertEquals("Sarah", (action.target as Target.SpecificPlayer).name)
    }

    @Test
    fun testAddPoison() {
        val parser = DslStreamParser(players, "Chris")
        val actions = parser.processChunk("PSN|P3|2\n") + parser.finish()

        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.AddPoison
        assertTrue(action.target is Target.SpecificPlayer)
        assertEquals("Mike", (action.target as Target.SpecificPlayer).name)
        assertEquals(2, action.amount)
    }

    @Test
    fun testCommanderDamageDefaultsToSpeakerSource() {
        val parser = DslStreamParser(players, "Chris")
        val actions = parser.processChunk("CMD|P2|4\n") + parser.finish()

        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.AddCommanderDamage
        assertEquals("p1-id", action.sourceId) // Chris
        assertEquals("p2-id", action.targetId) // Sarah
        assertEquals(4, action.amount)
    }

    @Test
    fun testCommanderDamageExplicitSourceTargetPair() {
        val parser = DslStreamParser(players, "Chris")
        val actions = parser.processChunk("CMD|P3>P2|5\n") + parser.finish()

        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.AddCommanderDamage
        assertEquals("p3-id", action.sourceId) // Mike
        assertEquals("p2-id", action.targetId) // Sarah
        assertEquals(5, action.amount)
    }

    @Test
    fun testCommanderDamageInboundToSpeaker() {
        val parser = DslStreamParser(players, "Alex")
        val alexPlayers = listOf(
            Player(id = "p1-id", name = "Alex", life = 40),
            Player(id = "p2-id", name = "Sarah", life = 40),
            Player(id = "p3-id", name = "Mike", life = 40),
            Player(id = "p4-id", name = "John", life = 40)
        )
        val alexParser = DslStreamParser(alexPlayers, "Alex")
        val actions = alexParser.processChunk("CMD|P4>S|10\n") + alexParser.finish()

        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.AddCommanderDamage
        assertEquals("p4-id", action.sourceId) // John (P4)
        assertEquals("p1-id", action.targetId) // Alex (S)
        assertEquals(10, action.amount)
    }

    @Test
    fun testCommanderDamageWithHyphenArrow() {
        val parser = DslStreamParser(players, "Chris")
        val actions = parser.processChunk("CMD|P4->S|10\n") + parser.finish()

        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.AddCommanderDamage
        assertEquals("p4-id", action.sourceId) // John
        assertEquals("p1-id", action.targetId) // Chris (S)
        assertEquals(10, action.amount)
    }

    @Test
    fun testCommanderDamageOutboundFromSpeaker() {
        val parser = DslStreamParser(players, "Chris")
        val actions = parser.processChunk("CMD|S>P2|4\n") + parser.finish()

        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.AddCommanderDamage
        assertEquals("p1-id", action.sourceId) // Chris (S)
        assertEquals("p2-id", action.targetId) // Sarah (P2)
        assertEquals(4, action.amount)
    }

    @Test
    fun testCommanderDamageByNamePair() {
        val parser = DslStreamParser(players, "Chris")
        val actions = parser.processChunk("CMD|John>Sarah|6\n") + parser.finish()

        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.AddCommanderDamage
        assertEquals("p4-id", action.sourceId) // John
        assertEquals("p2-id", action.targetId) // Sarah
        assertEquals(6, action.amount)
    }

    @Test
    fun testOpponentsAndAllTargets() {
        val parser = DslStreamParser(players, "Chris")
        val chunkActions = parser.processChunk("DMG|OPP|2 GN|ALL|1\n")
        val finalActions = parser.finish()
        val all = chunkActions + finalActions

        assertEquals(2, all.size)
        val dmg = all[0] as MtgAction.ModifyLife
        assertEquals(Target.Opponents, dmg.target)
        assertEquals(-2, dmg.amount)

        val gn = all[1] as MtgAction.ModifyLife
        assertEquals(Target.All, gn.target)
        assertEquals(1, gn.amount)
    }

    @Test
    fun testStreamingAcrossArbitraryChunkBoundaries() {
        val parser = DslStreamParser(players, "Chris")

        val r1 = parser.processChunk("DM")
        assertTrue(r1.isEmpty())

        val r2 = parser.processChunk("G|S")
        assertTrue(r2.isEmpty())

        val r3 = parser.processChunk("|10\n")
        assertEquals(1, r3.size)
        val action1 = r3[0] as MtgAction.ModifyLife
        assertEquals(-10, action1.amount)

        val r4 = parser.processChunk("GN|S|4")
        // Token is at buffer end with no trailing delimiter yet
        assertTrue(r4.isEmpty())

        val r5 = parser.finish()
        assertEquals(1, r5.size)
        val action2 = r5[0] as MtgAction.ModifyLife
        assertEquals(4, action2.amount)
    }

    @Test
    fun testTolerantToConversationalFillerAndPrefixes() {
        val parser = DslStreamParser(players, "Chris")
        val actions = parser.processChunk("Understood! Executing: C:DMG|T:S|V:5 and that concludes the turn.") + parser.finish()

        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.ModifyLife
        assertEquals(Target.Self, action.target)
        assertEquals(-5, action.amount)
    }

    @Test
    fun testReducerArithmeticCalculations() {
        var state = GameState(players = players, isSetupPhase = false)

        fun applyAction(action: MtgAction, speaker: String) {
            state = state.copy(
                players = state.players.map { p ->
                    val targeted = when (action) {
                        is MtgAction.ModifyLife -> when (action.target) {
                            is Target.Self -> p.name == speaker
                            is Target.Opponents -> p.name != speaker
                            is Target.All -> true
                            is Target.SpecificPlayer -> p.id == action.target.id
                        }
                        is MtgAction.SetLife -> when (action.target) {
                            is Target.Self -> p.name == speaker
                            is Target.Opponents -> p.name != speaker
                            is Target.All -> true
                            is Target.SpecificPlayer -> p.id == action.target.id
                        }
                        is MtgAction.HalveLife -> when (action.target) {
                            is Target.Self -> p.name == speaker
                            is Target.Opponents -> p.name != speaker
                            is Target.All -> true
                            is Target.SpecificPlayer -> p.id == action.target.id
                        }
                        is MtgAction.DoubleLife -> when (action.target) {
                            is Target.Self -> p.name == speaker
                            is Target.Opponents -> p.name != speaker
                            is Target.All -> true
                            is Target.SpecificPlayer -> p.id == action.target.id
                        }
                        is MtgAction.AddPoison -> when (action.target) {
                            is Target.Self -> p.name == speaker
                            is Target.Opponents -> p.name != speaker
                            is Target.All -> true
                            is Target.SpecificPlayer -> p.id == action.target.id
                        }
                        is MtgAction.AddCommanderDamage -> p.id == action.targetId
                    }

                    if (!targeted) p
                    else when (action) {
                        is MtgAction.ModifyLife -> p.copy(life = p.life + action.amount)
                        is MtgAction.SetLife -> p.copy(life = action.amount)
                        is MtgAction.HalveLife -> p.copy(life = kotlin.math.floor(p.life / 2.0).toInt())
                        is MtgAction.DoubleLife -> p.copy(life = p.life * 2)
                        is MtgAction.AddPoison -> p.copy(poison = p.poison + action.amount)
                        is MtgAction.AddCommanderDamage -> {
                            val current = p.commanderDamage[action.sourceId] ?: 0
                            p.copy(
                                life = p.life - action.amount,
                                commanderDamage = p.commanderDamage + (action.sourceId to (current + action.amount))
                            )
                        }
                    }
                }
            )
        }

        // Damage Chris (speaker) for 7
        applyAction(MtgAction.ModifyLife(Target.Self, -7), "Chris")
        assertEquals(33, state.players.first { it.name == "Chris" }.life)

        // Set Chris's life to 20
        applyAction(MtgAction.SetLife(Target.Self, 20), "Chris")
        assertEquals(20, state.players.first { it.name == "Chris" }.life)

        // Halve Chris's life: floor(20 / 2) = 10
        applyAction(MtgAction.HalveLife(Target.Self), "Chris")
        assertEquals(10, state.players.first { it.name == "Chris" }.life)

        // Double Chris's life: 10 * 2 = 20
        applyAction(MtgAction.DoubleLife(Target.Self), "Chris")
        assertEquals(20, state.players.first { it.name == "Chris" }.life)

        // Add 3 poison to Mike
        applyAction(MtgAction.AddPoison(Target.SpecificPlayer("p3-id", "Mike"), 3), "Chris")
        assertEquals(3, state.players.first { it.name == "Mike" }.poison)

        // Chris hits Sarah for 4 commander damage
        applyAction(MtgAction.AddCommanderDamage("p1-id", "p2-id", 4), "Chris")
        val sarah = state.players.first { it.name == "Sarah" }
        assertEquals(36, sarah.life) // Life drops by 4
        assertEquals(4, sarah.commanderDamage["p1-id"]) // Commander damage recorded
    }

    @Test
    fun testSetLifeDsl() {
        val parser = DslStreamParser(players, "Sarah")
        val actions = parser.processChunk("SET|ALL|2\n") + parser.finish()

        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.SetLife
        assertEquals(Target.All, action.target)
        assertEquals(2, action.amount)
    }

    @Test
    fun testPoisonWithMarkdownBulletsAndCommentary() {
        // Sarah speaks: "Chris has three poison counters"
        // Even if the model emits markdown formatting around it:
        val parser = DslStreamParser(players, "Sarah")
        val rawInput = "* **P1:** PSN|P1|3 (Chris has 3 poison counters)\n"
        val actions = parser.processChunk(rawInput) + parser.finish()

        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.AddPoison
        assertTrue(action.target is Target.SpecificPlayer)
        assertEquals("Chris", (action.target as Target.SpecificPlayer).name)
        assertEquals(3, action.amount)
    }

    @Test
    fun testStreamingCommanderDamageAcrossPipeBoundary() {
        // Reproduces exact chunks from on-device run:
        // Chunk 1: "CMD"
        // Chunk 2: "|S>"
        // Chunk 3: "P3|"
        // Chunk 4: "10"
        val alexPlayers = listOf(
            Player(id = "p1-id", name = "Alex", life = 40),
            Player(id = "p2-id", name = "Sarah", life = 40),
            Player(id = "p3-id", name = "Mike", life = 40),
            Player(id = "p4-id", name = "John", life = 40)
        )
        val parser = DslStreamParser(alexPlayers, "Alex")

        val c1 = parser.processChunk("CMD")
        assertTrue(c1.isEmpty())

        val c2 = parser.processChunk("|S>")
        assertTrue(c2.isEmpty())

        val c3 = parser.processChunk("P3|")
        // Incomplete command! Must NOT prematurely emit with default value 1!
        assertTrue(c3.isEmpty())

        val c4 = parser.processChunk("10")
        val c5 = parser.finish()
        val all = c4 + c5

        assertEquals(1, all.size)
        val action = all[0] as MtgAction.AddCommanderDamage
        assertEquals(10, action.amount)
        assertEquals("p1-id", action.sourceId) // Alex (S)
        assertEquals("p3-id", action.targetId) // Mike (P3)
    }
}
