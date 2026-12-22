package app.localchat.chat

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolsTest {
    private val rows = Tools.panel(
        JSONObject(
            """{"off":["github","gone"],
            "builtins":[{"group":"web","title":"Web search","description":"Looks things up"},{"group":"shell","title":"Commands","off":true,"opt_in":true},{"group":"files","off":true,"usable":false,"reason":"No folder"}],
            "addons":[{"id":"mail","title":"Mail","tools":3},{"id":"cal","title":"Calendar","needs_connection":true,"off":true}],
            "servers":[{"name":"github"}],"connectors":[{"id":"c1","name":"Notes"}]}""",
        ),
    )

    private fun row(id: String) = rows.first { it.id == id }

    @Test fun thePanelSaysWhatIsOnAndWhyNot() {
        assertEquals(listOf("web", "mail", "connector:c1"), rows.filter(Switch::on).map(Switch::id))
        assertEquals("No folder", row("files").detail)
        assertEquals("3 tools", row("mail").detail)
        assertTrue(row("cal").detail.startsWith("Needs a connection"))
    }

    @Test fun savingNeverTurnsOnWhatThisModelDoesNotHave() {
        assertEquals(false, row("gone").usable)
        val changed = rows.map { if (it.id == "github") it.copy(on = true) else it }
        assertEquals(listOf("gone"), Switches().with(SwitchKind.MCP, changed).mcpOff)
    }

    @Test fun aChangeWritesOnlyItsOwnKind() {
        val switches = Switches().with(SwitchKind.BUILTIN, rows.map { if (it.id == "shell") it.copy(on = true) else it })
        assertEquals(Switches(builtinsOff = listOf("files"), builtinsOn = listOf("shell")), switches)
        assertEquals(setOf("builtins_off", "builtins_on"), switches.json().keys().asSequence().toSet())
        assertEquals("&builtins_off=files&builtins_on=shell", switches.query())
    }

    @Test fun whatWasNeverTouchedKeepsTheServersChoice() {
        val applied = Switches(builtinsOff = listOf("web")).applied(rows)
        assertEquals(false, applied.first { it.id == "web" }.on)
        assertEquals(false, applied.first { it.id == "shell" }.on)
        assertEquals(false, applied.first { it.id == "cal" }.on)
        assertEquals(true, applied.first { it.id == "mail" }.on)
        assertTrue(Switches().untouched)
        assertEquals(false, Switches(mcpOff = emptyList()).untouched)
    }

    @Test fun namesTheServerDoesNotKnowAreLeftOut() {
        val old = Switches(builtinsOff = listOf("web", "removed"), addonsOff = listOf("uninstalled"))
        assertEquals(Switches(builtinsOff = listOf("web"), addonsOff = emptyList()), old.known(rows))
    }

    @Test fun switchesSurviveBeingSaved() {
        val switches = Switches(builtinsOff = listOf("web"), skillsOff = emptyList())
        assertEquals(switches, Switches.of(switches.json()))
        assertEquals(Switches(), Switches.of(null))
    }
}
