package app.localchat.phone

import android.Manifest
import android.app.Application
import android.content.Intent
import android.provider.AlarmClock
import androidx.test.core.app.ApplicationProvider
import app.localchat.core.text
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What the model may ask of the phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhoneToolsTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun args(vararg pairs: Pair<String, Any>) = JSONObject(mapOf(*pairs))

    @Test fun onlyWhatIsSwitchedOnAndPermittedIsOffered() {
        val rules = PhoneRules(app)
        assertTrue(rules.allowed().isEmpty())
        PhoneTool.entries.forEach { rules.set(it, true) }
        assertEquals(setOf(PhoneTool.ALARMS), rules.allowed()) // the others wait for Android's permission
        shadowOf(app).grantPermissions(Manifest.permission.READ_CONTACTS)
        assertEquals(setOf(PhoneTool.ALARMS, PhoneTool.CONTACTS), rules.allowed())
        assertEquals(listOf(PhoneAction.ALARM, PhoneAction.TIMER), PhoneAction.tools(setOf(PhoneTool.ALARMS)).map { it.getJSONObject("function").getString("name") })
    }

    @Test fun nonsenseIsRefusedWithWordsForTheModel() {
        fun wrong(name: String, vararg pairs: Pair<String, Any>) = assertThrows(IllegalArgumentException::class.java) { PhoneAction.of(name, args(*pairs)) }.message
        assertEquals("time must look like 07:30.", wrong(PhoneAction.ALARM, "time" to "tonight"))
        assertEquals("The end is before the start.", wrong(PhoneAction.ADD, "title" to "Dentist", "start" to "2026-12-23T15:00", "end" to "2026-12-23T14:30"))
        assertEquals("start must look like 2026-12-24T18:30.", wrong(PhoneAction.ADD, "title" to "Dentist", "start" to "Wed", "end" to "Thu"))
        assertEquals("There is no tool phone_call.", wrong("phone_call"))
    }

    @Test fun theAlarmIsSetAsThePersonChangedIt() = runBlocking {
        val asked = PhoneAction.of(PhoneAction.ALARM, args("time" to "19:30", "label" to "Water the beds"))
        assertEquals("19:30 · Water the beds", asked.detail)
        val result = PhoneHands(app).act(asked.changed(mapOf("time" to "20:15 ")))
        val sent = shadowOf(app).nextStartedActivity
        assertEquals(AlarmClock.ACTION_SET_ALARM, sent.action)
        assertEquals(listOf(20, 15), listOf(AlarmClock.EXTRA_HOUR, AlarmClock.EXTRA_MINUTES).map { sent.getIntExtra(it, -1) })
        assertTrue(sent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertEquals("Set an alarm for 20:15", result.text("done"))
    }

    @Test fun theListOfDeedsStaysShort() {
        val rules = PhoneRules(app)
        repeat(30) { rules.note(Deed("Deed $it", "Garden", it.toLong())) }
        assertEquals(20, rules.deeds().size)
        assertEquals("Deed 29", rules.deeds().first().what)
    }
}
