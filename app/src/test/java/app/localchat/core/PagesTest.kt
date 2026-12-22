package app.localchat.core

import app.localchat.Access
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pages, their addresses, and the way between them. */
class PagesTest {
    @Test fun linksOfTheServerOpenPagesOfTheApp() {
        assertEquals(Page(Place.CHAT, "c1"), Page.ofWeb("/app/chats/c1"))
        assertEquals(Page(Place.AUTOMATION, "t1"), Page.ofWeb("/app/triggers/t1?tab=runs"))
        assertEquals(Page(Place.WORKFLOW, "w1"), Page.ofWeb("/app/automations/workflows/w1"))
        assertEquals(Page(Place.SKILL, "user", "my skill"), Page.ofWeb("/app/skills/edit/user/my%20skill"))
        assertEquals(Page(Place.AGENTS), Page.ofWeb("/app/chats/agents"))
        assertEquals(Page(Place.PROJECTS), Page.ofWeb("/app/projects/"))
    }

    @Test fun otherLinksOpenNothing() =
        listOf("", "https://elsewhere.example/app/files", "//elsewhere.example", "/app/nodes/n1", "/app/projects/../users", "/app/projects/a/b", "/app/chats/connectors", "/app/automations/new").forEach { assertNull(it, Page.ofWeb(it)) }

    @Test fun aPageKnowsItsAddressOnTheWeb() {
        assertEquals("/app/projects/a%2Fb", Page(Place.PROJECT, "a/b").web)
        assertEquals("/app/files", Page(Place.FILES).web)
        assertNull(Page(Place.CHAT).web)
        assertNull(Page(Place.INBOX).web)
    }

    @Test fun theWayIsKeptAsText() {
        val trail = Trail().to(Page(Place.MORE)).to(Page(Place.FILE, "/My files/50% +1/ü\n.txt")).to(Page(Place.SKILL, "user", ""))
        assertEquals(trail, Trail.read(trail.write()))
        assertEquals(Trail(), Trail.read("CHAT\nGONE_IN_THIS_VERSION/x"))
        assertEquals(Trail(), Trail.read(""))
    }

    @Test fun backWalksTheWay() {
        val deep = listOf(Page(Place.MORE), Page(Place.PROJECTS), Page(Place.PROJECT, "p"), Page(Place.AUTOMATION, "t")).fold(Trail(), Trail::to)
        assertEquals(Page(Place.PROJECT, "p"), deep.back()!!.here)
        assertEquals(Page(Place.PROJECTS), deep.to(Page(Place.PROJECTS)).here)
        assertEquals(3, deep.to(Page(Place.PROJECTS)).pages.size)
        assertEquals(listOf(Trail.HOME, Page(Place.LIBRARY)), deep.to(Page(Place.LIBRARY)).pages)
        assertEquals(Trail(), deep.to(Page(Place.CHAT)))
        assertNull(Trail().back())
    }

    @Test fun nobodyStaysOnAPageTheyMayNotOpen() {
        val deep = Trail().to(Page(Place.MORE)).to(Page(Place.MODELS)).to(Page(Place.LICENSES))
        assertEquals(deep, deep.allowed(Access.FULL))
        assertEquals(Page(Place.MORE), deep.allowed(Access(admin = false)).here)
        assertEquals(Trail(), Trail().to(Page(Place.AGENTS)).allowed(Access(admin = false, granted = setOf("triggers"))))
    }
}
