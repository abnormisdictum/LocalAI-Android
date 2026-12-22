package app.localchat.chat

import app.localchat.agents.Agent
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandsTest {
    private val names = CommandNames(
        skills = listOf(Switch(SwitchKind.SKILL, "s1", "summarise", "Short version"), Switch(SwitchKind.SKILL, "s2", "goal", "A skill with a taken name")),
        agents = listOf(Agent("a1", "Home"), Agent("a2", "Home Helper")),
        agentsOn = true,
        own = listOf(OwnCommand("mail", "Write a mail", "Write a mail to {{who}} about {{topic}}", listOf("who" to "", "topic" to "nothing"))),
    )

    private fun read(text: String) = Commands.read(text, names)

    @Test fun aMessageOrAPathIsNoCommand() {
        listOf("hello", "/etc/hosts is broken", "/ hello", "/models").forEach { assertEquals(it, null, read(it)) }
    }

    @Test fun goals() {
        assertEquals(Order.SetGoal("write the report"), read("/goal write the report"))
        assertEquals(Order.ClearGoal, read("/goal clear"))
        assertEquals(Order.ResumeGoal, read("/goal Resume"))
        assertTrue(read("/goal") is Order.Wrong)
    }

    @Test fun loopsTakeAnIntervalOrLeaveItToTheModel() {
        assertEquals(Order.Repeat("2h", "check the prices"), read("/loop 2h check the prices"))
        assertEquals(Order.Repeat("1h30m", "look"), read("/loop 1h30m look"))
        assertEquals(Order.Repeat("", "2nd look at it"), read("/loop 2nd look at it"))
        assertEquals(Order.StopLoops, read("/loop stop"))
        assertTrue(read("/loop 5m") is Order.Wrong)
    }

    @Test fun skillsRunByNameButNeverOverABuiltInCommand() {
        assertEquals(Order.Send("this page", Aim(skill = "summarise")), read("/summarise this page"))
        assertEquals(Order.Send("run", Aim(skill = "goal")), read("/skill goal run"))
        assertEquals(Order.SetGoal("run"), read("/goal run"))
        assertTrue(read("/skill unknown") is Order.Wrong)
    }

    @Test fun theAgentWithTheLongestFittingNameGetsTheTask() {
        assertEquals(Order.Send("lights off", Aim(agent = "a2")), read("/agent home helper lights off"))
        assertEquals(Order.Send("lights off", Aim(agent = "a1")), read("/agent Home lights off"))
        assertTrue(read("/agent Home") is Order.Wrong)
        assertTrue(Commands.read("/agent Home lights off", names.copy(agentsOn = false)) is Order.Wrong)
    }

    @Test fun ownCommandsFillTheirWords() {
        assertEquals(Order.Write("Write a mail to Sam about the new car"), read("/mail Sam the new car"))
        assertEquals(Order.Write("Write a mail to Sam about nothing"), read("/mail Sam"))
        // What is typed is put in as it is, even when it looks like a pattern.
        assertEquals("cost: \$1 \\2 {{b}}", OwnCommand("x", "", "cost: {{a}}", listOf("a" to "")).expand("\$1 \\2 {{b}}"))
        assertEquals("Use the clock tool. now", OwnCommand("t", "", tool = "clock").expand("now"))
    }

    @Test fun ownCommandsAreReadFromTheirFile() {
        val file = JSONObject("""{"commands":[{"name":"mail","description":"d","template":"To {{who}}","args":[{"name":"who","default":"all"}]},{"name":"empty"}]}""")
        assertEquals(listOf(OwnCommand("mail", "d", "To {{who}}", listOf("who" to "all"))), Commands.own(file))
    }

    @Test fun theListNarrowsAsOneTypesAndGoesOnceTheCommandIsWritten() {
        fun rows(text: String) = Commands.rows(text, names).map(CommandRow::name)
        assertTrue(rows("/").containsAll(listOf("/mail", "/goal", "/loop", "/summarise", "/agent")))
        assertEquals(1, rows("/").count { it == "/goal" })
        assertEquals(listOf("/summarise"), rows("/su"))
        assertEquals(listOf("Home Helper"), rows("/agent help"))
        assertEquals(emptyList<String>(), rows("/goal write"))
        assertEquals(emptyList<String>(), rows("/compact"))
        assertEquals(emptyList<String>(), rows("hello"))
        assertEquals(false, "/skill" in Commands.rows("/", CommandNames()).map(CommandRow::name))
    }
}
