package io.github.efrul.ozersheli.ui.automations

import android.app.Application
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.AppGraph
import io.github.efrul.ozersheli.PlainApp
import io.github.efrul.ozersheli.data.db.OzerDatabase
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.engine.AutomationCheck
import io.github.efrul.ozersheli.engine.Plan
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.screenshots.ShotDevice
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.WidgetShots
import io.github.efrul.ozersheli.screenshots.captureScreen
import io.github.efrul.ozersheli.screenshots.setThemed
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalTime

/** The steps with words of the user's in them: what is written stays as it is, and the rest is chosen next to it. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.MINI_PHONE, application = PlainApp::class)
class WrittenFormsTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val pieces = AutomationPieces(app)
    private val picked = mutableListOf<PlanStep>()

    private val places = listOf(
        SavedPlace(SavedPlace.HOME),
        SavedPlace(SavedPlace.WORK),
        SavedPlace("p1", "בית הספר", address = "הרצל 5"),
    )

    private fun open(current: PlanCall? = null, asks: Boolean = false, trigger: PlanCall? = null) = compose.setThemed {
        DoPanel(
            onPick = { picked += it },
            onWords = { false },
            onDismiss = {},
            current = current,
            picks = remember { AppPicks(places = { places }) },
            asks = asks,
            trigger = trigger,
        )
    }

    private fun words(text: String) = JsonPrimitive(text)

    private fun said(text: String) = JsonObject(mapOf("said" to JsonPrimitive(text)))

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    private fun said(step: PlanStep) = pieces.step(step, null).text

    @Test
    fun aWaitIsAReadyTimeOrAnother() {
        open()
        tap("המתנה")
        tap("5 דקות")
        compose.captureScreen("automation_do_wait")
        compose.onNodeWithText("אישור").performClick()
        assertEquals("steps.wait", picked.last().call)
        assertEquals(mapOf("duration" to JsonPrimitive(300)), picked.last().args)
        assertEquals("להמתין 5 דקות", said(picked.last()))
    }

    @Test
    fun aWaitOpensWithItsTime() {
        open(PlanCall("steps.wait", mapOf("duration" to JsonPrimitive(1200))))
        compose.onNodeWithText("20 דקות").assertIsSelected()
    }

    @Test
    fun smallStepsOfThePhone() {
        open()
        tap("אמירה בקול")
        compose.onNodeWithContentDescription("מה לומר?").performTextReplacement("בוקר טוב {1}")
        compose.onNodeWithText("אישור").performClick()
        assertEquals("speech.say", picked.last().call)
        assertEquals(mapOf("text" to words("בוקר טוב {{1}}")), picked.last().args)
        assertEquals("לומר בקול: בוקר טוב {1}", said(picked.last()))
        compose.onNodeWithContentDescription("חזרה").performClick()
        tap("זמן עד כיבוי המסך")
        tap("10 דקות")
        assertEquals("לכבות את המסך אחרי 10 דקות", said(picked.last()))
        compose.onNodeWithContentDescription("חזרה").performClick()
        tap("רטט קצר")
        assertEquals("phone.vibrate", picked.last().call)
    }

    @Test
    fun aTimerOpensOnHowLongItIs() {
        open(PlanCall("timer.set", mapOf("duration" to JsonPrimitive(25 * 60))))
        compose.onNodeWithText("25 דקות").assertIsSelected()
        tap("10 דקות")
        compose.captureScreen("automation_do_timer")
        compose.onNodeWithText("אישור").performClick()
        assertEquals("טיימר: 10 דקות", said(picked.last()))
    }

    @Test
    fun aLevelThatWasSaidIsAmongTheOthers() {
        open(PlanCall("brightness.set", mapOf("level" to JsonPrimitive(45))))
        compose.onNodeWithText("45%").assertIsSelected()
        compose.captureScreen("automation_do_level")
        tap("100%")
        compose.onNodeWithText("אישור").performClick()
        assertEquals("בהירות מלאה", said(picked.last()))
    }

    @Test
    fun aCallIsToWhomIsWritten() {
        open()
        tap("שיחה")
        compose.onNodeWithText("אישור").assertIsNotEnabled()
        compose.onNodeWithContentDescription("למי להתקשר?").performTextReplacement("סבתא")
        compose.captureScreen("automation_do_call")
        compose.onNodeWithText("אישור").performClick()
        assertEquals("phone.call", picked.last().call)
        assertEquals("להתקשר לסבתא", said(picked.last()))
    }

    @Test
    fun theMessageIsReadAloud_onlyWhereOneStartsIt() {
        open(trigger = PlanCall("trigger.message"))
        tap("הקראת ההודעה")
        assertEquals("notifications.aloud", picked.last().call)
        assertEquals("להקריא את ההודעה", said(picked.last()))
    }

    @Test
    fun withoutAMessageThereIsNothingToReadAloud() {
        open(trigger = PlanCall("trigger.charging"))
        compose.onAllNodesWithText("הקראת ההודעה").assertCountEquals(0)
    }

    /** Seen on the phone: "בעוד עשרים דקות לצאת" was a reminder "לצאת" that came twenty minutes late. */
    @Test
    fun aReminderKeepsItsWords_andItsTimeIsChosenNextToThem() {
        val text = "בעוד עשרים דקות לצאת {לא לשכוח}"
        open()
        compose.onNodeWithText("תזכורת").performClick()
        compose.onNodeWithText("אישור").assertIsNotEnabled()
        compose.onNodeWithContentDescription("על מה להזכיר?").performTextReplacement(text)
        compose.onNodeWithText("מיד").assertIsSelected()
        compose.onNodeWithText("אישור").assertIsEnabled().performClick()
        val now = picked.single()
        assertEquals("reminders.create", now.call)
        assertEquals(mapOf("text" to words("בעוד עשרים דקות לצאת {{לא לשכוח}}"), "when" to words("{now}")), now.args)
        assertEquals("תזכורת: $text", pieces.step(now, null).text)

        compose.onNodeWithText("זמן אחר…").performScrollTo().performClick()
        compose.onNodeWithText("לפני").assertDoesNotExist()
        compose.onNodeWithText("45").performTextReplacement("25")
        compose.onAllNodesWithText("אישור").onLast().performClick()
        compose.onNodeWithText("בעוד 25 דקות").assertIsSelected()
        compose.onNodeWithText("אישור").performClick()
        assertEquals(said("בעוד 25 דקות"), picked.last().args["when"])
        assertEquals("תזכורת בעוד 25 דקות: $text", pieces.step(picked.last(), null).text)
    }

    @Test
    fun aReminderThatWasSaidOpensWithItsWordsAndItsTime() {
        val args = mapOf("text" to words("לצאת"), "when" to said("מחר בבוקר"))
        open(PlanCall("reminders.create", args))
        compose.onNodeWithText("לצאת").assertIsDisplayed()
        compose.onNodeWithText("מחר בבוקר").assertIsSelected()
        compose.onNodeWithText("אישור").performClick()
        assertEquals(args, picked.single().args)
        compose.onNodeWithText("בעוד שעה").performClick()
        compose.onNodeWithText("מחר בבוקר").assertDoesNotExist()
        compose.onNodeWithText("אישור").performClick()
        assertEquals(said("בעוד שעה"), picked.last().args["when"])
    }

    @Test
    fun aMessageHasWhoItIsToAndWhatItSays() {
        open()
        compose.onNodeWithText("הודעה").performClick()
        compose.captureScreen("automation_do_message")
        compose.onNodeWithContentDescription("מה לכתוב?").performTextReplacement("אגיע בעוד שעה")
        compose.onNodeWithText("אישור").assertIsNotEnabled()
        compose.onNodeWithContentDescription("למי?").performTextReplacement("אמא")
        compose.onNodeWithText("אישור").performClick()
        val sms = picked.single()
        assertEquals("sms.compose", sms.call)
        assertEquals(
            mapOf("contact" to words("אמא"), "text" to words("אגיע בעוד שעה"), "app" to words("sms")),
            sms.args,
        )
        assertEquals("הודעה לאמא: אגיע בעוד שעה", pieces.step(sms, null).text)
        compose.onNodeWithText("וואטסאפ").performClick()
        compose.onNodeWithText("אישור").performClick()
        assertEquals("whatsapp.send", picked.last().call)
        assertEquals(sms.args - "app", picked.last().args)
        assertEquals("וואטסאפ לאמא: אגיע בעוד שעה", pieces.step(picked.last(), null).text)
    }

    /** "לשאול בכל פעם" (U45), of a personal action: the step is made without the value, and opens without it again. */
    @Test
    fun aMessageMayAskWhatToWriteEachTime() {
        open(asks = true)
        compose.onNodeWithText("הודעה").performClick()
        compose.onNodeWithContentDescription("למי?").performTextReplacement("אמא")
        compose.onNodeWithText("מה לכתוב").performClick()
        compose.onNodeWithContentDescription("מה לכתוב?").assertDoesNotExist()
        compose.captureScreen("action_edit_ask")
        compose.onNodeWithText("אישור").performClick()
        assertEquals(mapOf("contact" to words("אמא"), "app" to words("sms")), picked.single().args)
        assertEquals("הודעה לאמא", pieces.step(picked.single(), null).text)
        compose.onNodeWithText("למי").performClick()
        compose.onNodeWithText("אישור").performClick()
        assertEquals("הודעה", pieces.step(picked.last(), null).text)
    }

    @Test
    fun aNoteThatAsksOpensSo() {
        open(PlanCall("notes.create"), asks = true)
        compose.onNodeWithText("לשאול בכל פעם").assertIsSelected().performClick()
        compose.onNodeWithText("אישור").assertIsNotEnabled()
        compose.onNodeWithContentDescription("מה לרשום?").performTextReplacement("חלב")
        compose.onNodeWithText("אישור").performClick()
        assertEquals(mapOf("text" to words("חלב")), picked.single().args)
    }

    /** An automation has nobody to ask, so there it is not offered. */
    @Test
    fun navigatingIsToASavedPlaceOrToWords() {
        open()
        compose.onNodeWithText("ניווט").performScrollTo().performClick()
        compose.onNodeWithText("לשאול בכל פעם").assertDoesNotExist()
        compose.onNodeWithText("אישור").assertIsNotEnabled()
        compose.captureScreen("automation_do_navigate")
        compose.onNodeWithContentDescription("לאן?").performTextReplacement("דיזנגוף סנטר")
        compose.onNodeWithText("אישור").performClick()
        assertEquals("navigate.to", picked.last().call)
        assertEquals(mapOf("destination" to JsonObject(mapOf("query" to words("דיזנגוף סנטר")))), picked.last().args)
        assertEquals("לנווט לדיזנגוף סנטר", pieces.step(picked.last(), null).text)
        compose.onNodeWithText("הביתה").performClick()
        compose.onNodeWithText("אישור").performClick()
        assertEquals(PlanStep("", "navigate.home", mapOf("place" to words("home"))), picked.last())
        assertEquals("לנווט הביתה", pieces.step(picked.last(), null).text)
        compose.onNodeWithText("לבית הספר").performClick()
        compose.onNodeWithText("אישור").performClick()
        assertEquals("לנווט לבית הספר", AutomationPieces(app) { places }.step(picked.last(), null).text)
    }

    @Test
    fun theFormOfAReminder() {
        open()
        compose.onNodeWithText("תזכורת").performClick()
        compose.onNodeWithContentDescription("על מה להזכיר?").performTextReplacement("בעוד עשרים דקות לצאת")
        compose.captureScreen("automation_do_reminder")
    }

    /** One that asks for a value that is filled in only when it runs is left as it was made. */
    @Test
    fun aStepWithAnAnswerOfAnotherIsNotOpenedAsWords() {
        val filled = PlanCall("notes.create", mapOf("text" to words("{s1.summary}")))
        assertTrue(!Written.NOTE.holds(filled))
        assertTrue(Written.NOTE.holds(PlanCall("notes.create", mapOf("text" to words("חלב")))))
        assertTrue(!Written.NOTE.holds(PlanCall("lists.add", mapOf("item" to words("חלב")))))
    }

    /** What the forms make are steps that the packs take as they are. */
    @Test
    fun theEngineTakesEveryStepOfTheForms(): Unit = runBlocking {
        val graph = AppGraph(app, WidgetShots.clock, OzerDatabase::inMemory)
        val times = listOf(
            ReminderTimes.NOW,
            ReminderTimes.later(1),
            ReminderTimes.later(90),
            ReminderTimes.at(LocalTime.of(0, 5)),
            ReminderTimes.at(LocalTime.of(10, 0)),
            ReminderTimes.at(LocalTime.of(20, 15)),
        )
        val contact = mapOf("contact" to words("אמא"), "text" to words("בדרך"))
        val steps = times.map { PlanStep("s1", "reminders.create", mapOf("text" to words("לצאת"), "when" to it)) } +
            PlanStep("s1", "sms.compose", contact + ("app" to words("sms"))) +
            PlanStep("s1", "whatsapp.send", contact) +
            PlanStep("s1", "notes.create", mapOf("text" to words("בדרך"))) +
            PlanStep("s1", "music.play", mapOf("query" to words("ניגונים")))
        steps.forEach { step ->
            val checked = graph.engine.check(Plan(steps = listOf(step)), listOf("צעד"))
            assertTrue("$step: $checked", checked is AutomationCheck.Ok)
        }
        assertEquals(LocalTime.of(10, 0), ReminderTimes.clock(ReminderTimes.at(LocalTime.of(10, 0))))
        assertEquals(90, ReminderTimes.minutes(ReminderTimes.later(90)))
    }
}
