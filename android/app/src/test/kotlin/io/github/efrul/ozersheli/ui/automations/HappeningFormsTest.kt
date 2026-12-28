package io.github.efrul.ozersheli.ui.automations

import android.app.Application
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.engine.CallPreview
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.platform.AppEntry
import io.github.efrul.ozersheli.screenshots.ShotDevice
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.captureScreen
import io.github.efrul.ozersheli.screenshots.setThemed
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The forms of what happens on the phone, between people and in the calendar ([Happening]). */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.MINI_PHONE, application = Application::class)
class HappeningFormsTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private val picked = mutableListOf<PlanCall>()
    private val apps = listOf("Waze", "WhatsApp", "ספוטיפיי").map { AppEntry(it.lowercase(), "", it, emptyList()) }
    private val picks = AppPicks(apps = { apps }, shuls = { listOf("אוהל משה", "המניין המרכזי") })

    private fun tools(kind: AutomationTool.Kind) = (Happening.entries.flatMap { it.tools.asList() } + MORE).map {
        AutomationTool(it, kind, name = it, icon = null, tags = emptyList(), params = emptyList())
    }.filter { it.id.startsWith("condition") == (kind == AutomationTool.Kind.CONDITION) }

    private fun openWhen(current: PlanCall? = null) = compose.setThemed {
        WhenPanel(
            tools = remember { tools(AutomationTool.Kind.TRIGGER) },
            current = current,
            preview = { CallPreview(ok = true, data = mapOf("text" to it.call)) },
            onPick = { picked += it },
            onDismiss = {},
            picks = picks,
        )
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()

    private fun write(field: String, text: String) =
        compose.onNodeWithContentDescription(field).performTextReplacement(text)

    private fun ok(): PlanCall {
        compose.onNodeWithText("אישור").performClick()
        return picked.last()
    }

    private fun words(text: String): JsonElement = JsonPrimitive(text)

    private fun days(vararg days: Int): JsonElement = JsonArray(days.map { JsonPrimitive(it) })

    private fun named(name: String): JsonElement = JsonObject(mapOf("query" to words(name)))

    @Test
    fun aMessageIsFromAnyoneOrFromOne() {
        openWhen()
        tap("הודעה")
        assertEquals(PlanCall("trigger.message"), ok())
        tap("מאדם מסוים")
        compose.onNodeWithText("אישור").assertIsNotEnabled()
        write("ממי?", "אמא")
        compose.captureScreen("automation_when_message")
        assertEquals(PlanCall("trigger.message", mapOf("from" to named("אמא"))), ok())
    }

    @Test
    fun aCallIsOneOfItsMoments() {
        openWhen(PlanCall("trigger.call.incoming", mapOf("from" to named("דני"))))
        compose.onNodeWithText("מאדם מסוים").assertIsSelected()
        assertEquals(mapOf("from" to named("דני")), ok().args)
        tap("מספר לא מוכר")
        assertEquals(PlanCall("trigger.call.stranger"), ok())
        tap("לא נענתה")
        compose.captureScreen("automation_when_call")
        assertEquals(PlanCall("trigger.call.over", mapOf("state" to words("missed"), "from" to named("דני"))), ok())
        write("עם מי? (לא חובה)", "")
        assertEquals(PlanCall("trigger.call.over", mapOf("state" to words("missed"))), ok())
    }

    @Test
    fun anAppIsWrittenOrPickedFromTheInstalledOnes() {
        openWhen()
        tap("אפליקציה")
        compose.onNodeWithText("אישור").assertIsNotEnabled()
        write("איזו אפליקציה?", "w")
        compose.onNodeWithText("WhatsApp").assertExists()
        compose.captureScreen("automation_when_app")
        tap("Waze")
        assertEquals(PlanCall("trigger.app.open", mapOf("app" to named("Waze"))), ok())
        tap("נסגרת")
        assertEquals("trigger.app.close", ok().call)
    }

    @Test
    fun anAlertNeedsAnAppOrWords() {
        openWhen()
        tap("התראה")
        compose.onNodeWithText("אישור").assertIsNotEnabled()
        write("מילים שכתובות בה", "משלוח {1}")
        compose.onNodeWithText("אישור").assertIsEnabled()
        assertEquals(PlanCall("trigger.alert", mapOf("words" to words("משלוח {{1}}"))), ok())
    }

    @Test
    fun anEventMayBeAWhileAhead_andTheCalendarMayChange() {
        openWhen()
        tap("היומן")
        tap("10 דקות לפני")
        write("מילים בשם האירוע (לא חובה)", "פגישה")
        compose.captureScreen("automation_when_calendar")
        assertEquals(
            PlanCall("trigger.event.start", mapOf("before" to JsonPrimitive(600), "words" to words("פגישה"))),
            ok(),
        )
        tap("היומן משתנה")
        tap("אירוע נמחק")
        assertEquals(PlanCall("trigger.calendar.change", mapOf("state" to words("removed"))), ok())
    }

    /** The triggers take only a time before: "אחרי" used to become the time itself. */
    @Test
    fun anEventHasNoAfter() {
        openWhen()
        tap("היומן")
        tap("זמן אחר…")
        compose.onNodeWithText("אחרי").assertDoesNotExist()
    }

    @Test
    fun aMinyanIsOfAPrayer_somewhere_aWhileAhead() {
        openWhen()
        tap("מניין")
        assertEquals(PlanCall("trigger.minyan", mapOf("before" to JsonPrimitive(600))), ok())
        tap("מנחה")
        tap("אוהל משה")
        compose.captureScreen("automation_when_minyan")
        tap("חצי שעה לפני")
        assertEquals(
            mapOf("prayer" to words("mincha"), "shul" to words("אוהל משה"), "before" to JsonPrimitive(1800)),
            ok().args,
        )
    }

    @Test
    fun aMinyanMayBeOnlyOnSomeDays() {
        openWhen()
        tap("מניין")
        tap("שחרית")
        listOf("יום שישי", "יום שבת").forEach {
            compose.onNodeWithContentDescription(it).performScrollTo().performClick()
        }
        assertEquals(
            mapOf("prayer" to words("shacharit"), "before" to JsonPrimitive(600), "days" to days(1, 2, 3, 4, 5)),
            ok().args,
        )
    }

    /** One that was said opens as it is: at the time itself, and on its days; every day is no `days`. */
    @Test
    fun aMinyanThatWasSaidOpensAsItIs() {
        openWhen(PlanCall("trigger.minyan", mapOf("days" to days(1, 2, 3, 4, 5, 6))))
        compose.onNodeWithText("בזמן עצמו").assertIsSelected()
        compose.onNodeWithContentDescription("יום שבת").assertIsOff()
        assertEquals(mapOf("days" to days(1, 2, 3, 4, 5, 6)), ok().args)
        compose.onNodeWithContentDescription("יום שבת").performScrollTo().performClick()
        assertEquals(PlanCall("trigger.minyan"), ok())
    }

    /** "לפני כל מניין", without how long. */
    @Test
    fun aMinyanThatWasSaidWithoutHowLongIsAsLongBefore() {
        openWhen(PlanCall("trigger.minyan", mapOf("lead" to JsonPrimitive("900"))))
        compose.onNodeWithText("בזמן עצמו").assertIsNotSelected()
        assertEquals(PlanCall("trigger.minyan", mapOf("before" to JsonPrimitive(900))), ok())
    }

    @Test
    fun aMinyanWithoutValuesIsNotANewOne() {
        openWhen(PlanCall("trigger.minyan"))
        compose.onNodeWithText("בזמן עצמו").assertIsSelected()
        assertEquals(PlanCall("trigger.minyan"), ok())
    }

    @Test
    fun anIntervalIsOfHoursOfTheDay_orOfDaysAtAnHour() {
        openWhen()
        tap("כל כמה זמן")
        val hours = mapOf("from" to words("08:00"), "to" to words("22:00"), "every" to words("1h"))
        assertEquals(PlanCall("trigger.every", hours), ok())
        compose.captureScreen("automation_when_every")
        tap("כל שבועיים")
        val weeks = mapOf("time" to words("08:00"), "every" to words("2w"))
        assertEquals(PlanCall("trigger.every.days", weeks), ok())
    }

    @Test
    fun aTagHasANameOrNone_andThePhoneHasItsMoments() {
        openWhen()
        tap("תג NFC")
        assertEquals(PlanCall("trigger.nfc"), ok())
        write("שם התג (לא חובה)", "מיטה")
        assertEquals(mapOf("tag" to words("מיטה")), ok().args)
        compose.onNodeWithContentDescription("חזרה").performClick()
        tap("הטלפון")
        tap("המסך נכבה")
        assertEquals(PlanCall("trigger.screen.state", mapOf("state" to words("off"))), picked.last())
    }

    @Test
    fun aModeOfThePhoneChanges() {
        openWhen()
        tap("מצב משתנה")
        tap("מצב טיסה נדלק")
        assertEquals(PlanCall("trigger.mode", mapOf("state" to words("airplane_on"))), picked.last())
        compose.onNodeWithContentDescription("חזרה").performClick()
        tap("מוזיקה מתנגנת")
        tap("המוזיקה נעצרת")
        assertEquals(PlanCall("trigger.music", mapOf("state" to words("stopped"))), picked.last())
        compose.onNodeWithContentDescription("חזרה").performClick()
        tap("התקנת אפליקציה")
        tap("אפליקציה מותקנת")
        assertEquals(PlanCall("trigger.installs", mapOf("state" to words("installed"))), picked.last())
    }

    @Test
    fun aDayOfTheMonth_someOfThem_orAPartOfIt() {
        compose.setThemed {
            IfPanel(
                tools = remember { tools(AutomationTool.Kind.CONDITION) },
                current = null,
                preview = { CallPreview(ok = true, data = mapOf("text" to "בין ה-25 ל-5 לחודש")) },
                onPick = { picked += it },
                onDismiss = {},
            )
        }
        fun month(vararg args: Pair<String, JsonElement>) = PlanCall("condition.monthday", mapOf(*args))
        tap("יום בחודש")
        tap("סוף החודש")
        assertEquals(month("period" to words("end")), ok())
        tap("25")
        assertEquals(month("day" to JsonPrimitive(25)), ok())
        tap("5")
        compose.captureScreen("automation_if_monthday")
        assertEquals(month("day" to JsonPrimitive(25), "to" to JsonPrimitive(5)), ok())
        // A third day begins again.
        tap("10")
        assertEquals(month("day" to JsonPrimitive(10)), ok())
    }

    @Test
    fun whatIsThereNow_anEventAnAlertOrAnApp() {
        compose.setThemed {
            IfPanel(
                tools = remember { tools(AutomationTool.Kind.CONDITION) },
                current = null,
                preview = { CallPreview(ok = true, data = mapOf("text" to "כשיש הודעה מאמא")) },
                onPick = { picked += it },
                onDismiss = {},
                picks = picks,
            )
        }
        tap("אירוע עכשיו")
        assertEquals(PlanCall("condition.event"), ok())
        compose.onNodeWithContentDescription("חזרה").performClick()
        tap("התראה מחכה")
        assertEquals(PlanCall("condition.alert"), ok())
        write("ממי? (לא חובה)", "אמא")
        compose.captureScreen("automation_if_alert")
        assertEquals(PlanCall("condition.alert", mapOf("from" to named("אמא"))), ok())
        compose.onNodeWithContentDescription("חזרה").performClick()
        tap("אפליקציה פתוחה")
        compose.onNodeWithText("אישור").assertIsNotEnabled()
        write("איזו אפליקציה?", "Waze")
        assertEquals(PlanCall("condition.app", mapOf("app" to named("Waze"))), ok())
    }

    @Test
    fun aConditionIsOfTheSunOrOfAPlace() {
        compose.setThemed {
            IfPanel(
                tools = remember { tools(AutomationTool.Kind.CONDITION) },
                current = PlanCall("condition.zmanim", mapOf("after" to words("sunset"))),
                preview = { CallPreview(ok = true, data = mapOf("text" to "אחרי השקיעה")) },
                onPick = { picked += it },
                onDismiss = {},
                places = PlacePicks(listOf(SavedPlace(SavedPlace.HOME))),
            )
        }
        compose.onNodeWithText("אחרי…").assertIsSelected()
        compose.captureScreen("automation_if_sun")
        assertEquals(mapOf("after" to words("sunset")), ok().args)
        tap("חשוך בחוץ")
        assertEquals(mapOf("light" to words("dark")), ok().args)
        compose.onNodeWithContentDescription("חזרה").performClick()
        tap("מקום")
        compose.onNodeWithText("מקום חדש").assertDoesNotExist()
        tap("הבית")
        assertEquals(PlanCall("condition.place", mapOf("place" to words("home"))), picked.last())
        compose.onNodeWithContentDescription("חזרה").performClick()
        tap("הטלפון")
        compose.captureScreen("automation_if_phone")
        tap("בזמן שיחה")
        assertEquals(PlanCall("condition.phone", mapOf("state" to words("call"))), picked.last())
    }

    /** What was said with more than the form shows is not opened in it, and is not cut by "אישור". */
    @Test
    fun whatTheFormDoesNotShowIsNotHeld() {
        assertFalse(Happening.MESSAGE.holds(PlanCall("trigger.message", mapOf("app" to named("Signal")))))
        val between = mapOf("after" to words("sunrise"), "before" to words("sunset"))
        assertFalse(Happening.SUN.holds(PlanCall("condition.zmanim", between)))
        assertTrue(Happening.SUN.holds(PlanCall("condition.zmanim", between - "after")))
    }

    private companion object {
        val MORE =
            listOf(
                "trigger.mode",
                "trigger.music",
                "trigger.installs",
                "condition.monthday",
                "trigger.screen.unlock",
                "trigger.screen.state",
                "trigger.phone.start",
                "condition.place",
                "condition.phone",
            )
    }
}
