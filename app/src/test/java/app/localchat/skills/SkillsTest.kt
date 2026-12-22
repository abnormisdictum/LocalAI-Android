package app.localchat.skills

import app.localchat.chat.Helper
import app.localchat.projects.Projects
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillsTest {
    @Test fun aSkillFileIsReadWithItsHead() {
        val draft = SkillDraft.of("---\r\nname: Weekly Review\r\ndescription: \"Looks back: at a week\"\r\nlicense: MIT\r\n---\r\n\r\n# Steps\r\n---\r\nEnd\r\n", "x.md")
        assertEquals("weekly-review", draft.name)
        assertEquals("Looks back: at a week", draft.description)
        assertEquals("# Steps\n---\nEnd", draft.body)
        assertNull(draft.problem)
    }

    @Test fun aFoldedDescriptionIsOneLine() =
        assertEquals("Use it when a week ends.", SkillDraft.of("---\ndescription: >-\n  Use it when\n  a week ends.\nname: a\n---\nDo it", "").description)

    @Test fun aFileWithoutAHeadIsNamedAfterItself() {
        val draft = SkillDraft.of("Just do it", "My notes_2.md")
        assertEquals("my-notes-2", draft.name)
        assertEquals("Just do it", draft.body)
        assertNotNull("it doesn't say when to use it", draft.problem)
    }

    @Test fun onlyTheServersNamesAreTaken() {
        val named = { name: String -> SkillDraft(name, "When", "Do").problem }
        listOf("a", "weekly-review", "v2").forEach { assertNull(it, named(it)) }
        listOf("", "Weekly", "a--b", "-a", "a-", "a b").forEach { assertNotNull(it, named(it)) }
    }

    @Test fun skillsSayWhereTheyComeFromAndWhatMayBeDone() {
        val skills = Skills.read(JSONObject("""{"skills":[
            {"name":"docx","layer":"builtin","description":"Word files"},
            {"name":"mail","layer":"addon","addon":"m&m","addon_title":"Mail"},
            {"name":"tidy","layer":"agent","agent":"a1","agent_name":"Helper","removable":true},
            {"name":"docx","layer":"personal","editable":true,"new":true},
            {"name":"bad","layer":"personal","editable":true,"invalid":"no description"},
            {"name":"old","layer":"shared","shadowed":"personal"}]}"""))
        assertEquals(listOf("bad", "docx", "tidy", "old", "mail", "docx"), skills.map { it.name })
        assertEquals(listOf("", "", "Helper", "", "Mail", ""), skills.map { it.from })
        assertEquals("addon=m%26m", skills[4].owner)
        assertEquals("agent=a1", skills[2].owner)
        assertTrue(skills[2].removable && !skills[2].editable && skills[0].broken)
        assertEquals("New", skills[1].state)
        assertTrue(skills[3].state.startsWith("Not used"))
        assertEquals("each has a key of its own", skills.size, skills.map { it.key }.toSet().size)
    }

    @Test fun onlyWorkingSkillsAreOffered() = assertEquals(listOf("good"), Skills.working(JSONObject("""{"skills":[
        {"name":"good"},{"name":"bad","invalid":"no description"},{"name":"old","shadowed":"personal"},{"name":"older","shadowed_by":"mail"}]}""")).map { it.getString("name") })

    @Test fun aWorkflowAndItsTriggerAreOneAutomation() {
        val work = Projects.work(JSONObject("""{"triggers":[{"id":"t1","name":"Plan","enabled":true,"agent_name":"Helper"},{"id":"t2","name":"Idea","proposed":true}],
            "workflows":[{"id":"w1","name":"Plan flow","trigger_id":"t1","enabled":true},{"id":"w2","name":"By hand","enabled":false}]}"""), listOf(JSONObject("""{"id":"l1","chat_id":"c1","prompt":"Check"}""")))
        assertEquals(listOf("t1" to true, "w2" to true), work.automations.map { it.key to it.steps })
        assertFalse(work.automations[1].on)
        assertEquals("c1", work.loops.single().chat)
    }
}
