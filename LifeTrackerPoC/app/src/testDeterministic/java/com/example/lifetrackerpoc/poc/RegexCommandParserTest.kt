package com.example.lifetrackerpoc.poc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RegexCommandParserTest {

    private lateinit var players: List<Player>
    private lateinit var parser: RegexCommandParser

    @Before
    fun setup() {
        players = listOf(
            Player(id = "p1-id", name = "Chris", life = 40),
            Player(id = "p2-id", name = "Sarah", life = 40),
            Player(id = "p3-id", name = "Mike", life = 40),
            Player(id = "p4-id", name = "John", life = 40)
        )
        parser = RegexCommandParser()
    }

    @Test
    fun testPoisonCountersWithNumberWords() {
        // Sarah speaks: "Chris has three poison counters"
        val actions = parser.parseTextToActions("Chris has three poison counters", "Sarah", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.AddPoison
        assertTrue(action.target is Target.SpecificPlayer)
        assertEquals("Chris", (action.target as Target.SpecificPlayer).name)
        assertEquals(3, action.amount)
    }

    @Test
    fun testGiveMikePoisonDigits() {
        val actions = parser.parseTextToActions("Give Mike 2 poison", "Chris", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.AddPoison
        assertTrue(action.target is Target.SpecificPlayer)
        assertEquals("Mike", (action.target as Target.SpecificPlayer).name)
        assertEquals(2, action.amount)
    }

    @Test
    fun testDamageSelf() {
        val actions = parser.parseTextToActions("I take 3 damage", "Chris", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.ModifyLife
        assertEquals(Target.Self, action.target)
        assertEquals(-3, action.amount)
    }

    @Test
    fun testGainSelf() {
        val actions = parser.parseTextToActions("I gain 5 life", "Chris", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.ModifyLife
        assertEquals(Target.Self, action.target)
        assertEquals(5, action.amount)
    }

    @Test
    fun testGainSpecificPlayer() {
        val actions = parser.parseTextToActions("Sarah gains three life", "Chris", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.ModifyLife
        assertTrue(action.target is Target.SpecificPlayer)
        assertEquals("Sarah", (action.target as Target.SpecificPlayer).name)
        assertEquals(3, action.amount)
    }

    @Test
    fun testOpponentsLoseLife() {
        val actions = parser.parseTextToActions("Each opponent loses 1 life", "Chris", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.ModifyLife
        assertEquals(Target.Opponents, action.target)
        assertEquals(-1, action.amount)
    }

    @Test
    fun testEveryoneTakesDamage() {
        val actions = parser.parseTextToActions("Everyone loses two life", "Chris", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.ModifyLife
        assertEquals(Target.All, action.target)
        assertEquals(-2, action.amount)
    }

    @Test
    fun testSetEveryoneLife() {
        val actions = parser.parseTextToActions("Set everyone's life to 2", "John", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.SetLife
        assertEquals(Target.All, action.target)
        assertEquals(2, action.amount)
    }

    @Test
    fun testSetSpecificPlayerLife() {
        val actions = parser.parseTextToActions("Chris is at 15 life", "Sarah", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.SetLife
        assertTrue(action.target is Target.SpecificPlayer)
        assertEquals("Chris", (action.target as Target.SpecificPlayer).name)
        assertEquals(15, action.amount)
    }

    @Test
    fun testHalveLife() {
        val actions = parser.parseTextToActions("Halve my life", "Chris", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.HalveLife
        assertEquals(Target.Self, action.target)
    }

    @Test
    fun testDoubleLife() {
        val actions = parser.parseTextToActions("Double Sarah's life", "Chris", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.DoubleLife
        assertTrue(action.target is Target.SpecificPlayer)
        assertEquals("Sarah", (action.target as Target.SpecificPlayer).name)
    }

    @Test
    fun testCommanderDamageExplicitSource() {
        // Sarah speaks: "Sarah takes 4 commander damage from me"
        // Target: Sarah, Source: Sarah (or speaker)
        val actions = parser.parseTextToActions("Sarah takes 4 commander damage from me", "Chris", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.AddCommanderDamage
        assertEquals("p1-id", action.sourceId) // Chris (speaker)
        assertEquals("p2-id", action.targetId) // Sarah
        assertEquals(4, action.amount)
    }

    @Test
    fun testCommanderDamageImplicitSource() {
        // Chris speaks: "Sarah takes 4 commander damage" -> defaults source to Chris
        val actions = parser.parseTextToActions("Sarah takes 4 commander damage", "Chris", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.AddCommanderDamage
        assertEquals("p1-id", action.sourceId) // Chris
        assertEquals("p2-id", action.targetId) // Sarah
        assertEquals(4, action.amount)
    }

    @Test
    fun testJohnCommanderHitsMeWithPeriod() {
        val alexPlayers = listOf(
            Player(id = "p1-id", name = "Alex", life = 40),
            Player(id = "p2-id", name = "Sarah", life = 40),
            Player(id = "p3-id", name = "Mike", life = 40),
            Player(id = "p4-id", name = "John", life = 40)
        )
        val actions = parser.parseTextToActions("John's Commander hits me for 10.", "Alex", alexPlayers)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.AddCommanderDamage
        assertEquals("p4-id", action.sourceId) // John
        assertEquals("p1-id", action.targetId) // Alex
        assertEquals(10, action.amount)
    }

    @Test
    fun testJohnCommanderDealsToMe() {
        val actions = parser.parseTextToActions("John's commander deals 10 to me", "Chris", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.AddCommanderDamage
        assertEquals("p4-id", action.sourceId) // John
        assertEquals("p1-id", action.targetId) // Chris
        assertEquals(10, action.amount)
    }

    @Test
    fun testJohnHitsMeForCommanderDamage() {
        val actions = parser.parseTextToActions("John hits me for 10 commander damage", "Chris", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.AddCommanderDamage
        assertEquals("p4-id", action.sourceId) // John
        assertEquals("p1-id", action.targetId) // Chris
        assertEquals(10, action.amount)
    }

    @Test
    fun testITakeCommanderDamageFromJohn() {
        val actions = parser.parseTextToActions("I take 10 commander damage from John", "Chris", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.AddCommanderDamage
        assertEquals("p4-id", action.sourceId) // John
        assertEquals("p1-id", action.targetId) // Chris
        assertEquals(10, action.amount)
    }

    @Test
    fun testIHitSarahForCommanderDamage() {
        val actions = parser.parseTextToActions("I hit Sarah for 4 commander damage", "Chris", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.AddCommanderDamage
        assertEquals("p1-id", action.sourceId) // Chris
        assertEquals("p2-id", action.targetId) // Sarah
        assertEquals(4, action.amount)
    }

    @Test
    fun testEachOpponentLosesHalfTheirLife() {
        val actions = parser.parseTextToActions("each opponent loses half their life", "John", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.HalveLife
        assertEquals(Target.Opponents, action.target)
    }

    @Test
    fun testEveryoneLosesHalfTheirLife() {
        val actions = parser.parseTextToActions("everyone loses half their life", "John", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.HalveLife
        assertEquals(Target.All, action.target)
    }

    @Test
    fun testILoseHalfMyLife() {
        val actions = parser.parseTextToActions("I lose half my life", "Chris", players)
        assertEquals(1, actions.size)
        val action = actions[0] as MtgAction.HalveLife
        assertEquals(Target.Self, action.target)
    }
}
