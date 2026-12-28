package io.github.efrul.ozersheli.ui.automations

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.data.prefs.SavedPlace
import io.github.efrul.ozersheli.data.prefs.SavedPosition
import io.github.efrul.ozersheli.designsystem.icon.OzerIcons
import io.github.efrul.ozersheli.designsystem.theme.OzerTheme
import io.github.efrul.ozersheli.designsystem.theme.StylePresets
import io.github.efrul.ozersheli.engine.AutomationTool
import io.github.efrul.ozersheli.engine.CallPreview
import io.github.efrul.ozersheli.engine.ConditionNode
import io.github.efrul.ozersheli.engine.PlanCall
import io.github.efrul.ozersheli.engine.PlanStep
import io.github.efrul.ozersheli.screenshots.Shots
import io.github.efrul.ozersheli.screenshots.setThemed
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * A picker that is opened right after the app started, before the packs were read (seen on a slow phone: the page has its
 * words at once, and "מתי?" came up empty and stayed on the tiles, also for a time that was already chosen), and the places
 * to arrive at or to leave.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [Shots.SDK], qualifiers = Shots.MINI_PHONE, application = Application::class)
class AutomationPickersTest {
    @get:Rule
    val compose = createComposeRule()

    private val loaded = listOf(
        "trigger.time.at",
        "trigger.zmanim",
        "trigger.headphones",
        "trigger.charging",
        "trigger.place.arrive",
        "trigger.place.leave",
    ).map {
        AutomationTool(
            it,
            AutomationTool.Kind.TRIGGER,
            name = it,
            icon = null,
            tags = emptyList(),
            params = emptyList(),
        )
    }
    private val beforeCandles = PlanCall(
        "trigger.zmanim",
        mapOf("event" to JsonPrimitive("candle_lighting"), "before" to JsonPrimitive(3_600)),
    )

    private var tools by mutableStateOf<List<AutomationTool>?>(null)
    private var picked: PlanCall? = null
    private var dismissed = 0
    private val places = listOf(
        SavedPlace(SavedPlace.HOME, address = "הרצל 10, ירושלים", position = SavedPosition(31.78, 35.21)),
        SavedPlace(SavedPlace.WORK),
        SavedPlace("1", "סבתא", address = "הנביאים 5, חיפה"),
    )

    private fun open(current: PlanCall?) = compose.setThemed {
        WhenPanel(
            tools = tools,
            current = current,
            preview = { CallPreview(ok = true, data = mapOf("text" to "שעה לפני הדלקת הנרות")) },
            onPick = { picked = it },
            onDismiss = { dismissed++ },
            today = LocalDate.of(2025, 12, 24),
            places = PlacePicks(places, add = { it.copy(id = "new") }),
        )
    }

    private fun place(tool: String, id: String) = PlanCall(tool, mapOf("place" to JsonPrimitive(id)))

    /** The middle of what is behind the panel is under it, so by its name and not by a touch there. */
    private fun touchOutside() =
        compose.onNodeWithContentDescription("סגירת הגיליון").performSemanticsAction(SemanticsActions.OnClick)

    private fun waiting() = compose.onNode(hasProgressBarRangeInfo(ProgressBarRangeInfo.Indeterminate))

    @Test
    fun thePanelSaysThatTheTilesAreOnTheirWay() {
        open(current = null)
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText("מתי?").assertIsDisplayed()
        waiting().assertIsDisplayed()
        tools = loaded
        waiting().assertDoesNotExist()
        listOf("שעה קבועה", "זמני היום", "אוזניות", "מטען").forEach { compose.onNodeWithText(it).assertIsDisplayed() }
    }

    @Test
    fun theOneBeingChangedOpensOnceTheTilesAreThere() {
        open(current = beforeCandles)
        compose.mainClock.advanceTimeBy(1_000)
        waiting().assertIsDisplayed()
        tools = loaded
        compose.onNodeWithText("הדלקת נרות").assertIsDisplayed()
        compose.onNodeWithText("שעה לפני").assertIsSelected()
        compose.onNodeWithText("חצי שעה לפני").performClick()
        compose.onNodeWithText("אישור").performClick()
        assertEquals(beforeCandles.args + ("before" to JsonPrimitive(1_800)), picked?.args)
    }

    /** A touch outside, a drag down and "back" lost what was filled in the form, without a word. */
    @Test
    fun aFormWithAChangeAsksBeforeItCloses() {
        tools = loaded
        open(current = beforeCandles)
        compose.onNodeWithText("חצי שעה לפני").performClick()
        touchOutside()
        compose.onNodeWithText("לשמור את השינויים?").assertIsDisplayed()
        assertEquals(0, dismissed)
        compose.onNodeWithText("שמירה").performClick()
        assertEquals(beforeCandles.args + ("before" to JsonPrimitive(1_800)), picked?.args)
    }

    @Test
    fun aFormThatWasOnlyOpenedClosesAtOnce() {
        tools = loaded
        open(current = beforeCandles)
        compose.onNodeWithText("שעה לפני").assertIsSelected()
        touchOutside()
        compose.waitForIdle()
        compose.onNodeWithText("לשמור את השינויים?").assertDoesNotExist()
        assertEquals(1, dismissed)
    }

    /** A date and days of the week do not go together: the last one chosen stays. */
    @Test
    fun aTimeIsOnADateOrOnDays() {
        tools = loaded
        open(current = null)
        compose.onNodeWithText("שעה קבועה").performClick()
        compose.onNodeWithText("בתאריך…").performClick()
        compose.onAllNodesWithText("אישור").onLast().performClick()
        compose.onNodeWithText("יום רביעי, 24 בדצמבר").assertIsSelected()
        compose.onNodeWithText("אישור").performClick()
        assertEquals(mapOf("time" to JsonPrimitive("07:00"), "date" to JsonPrimitive("2025-12-24")), picked?.args)
        compose.onNodeWithContentDescription("יום ראשון").performClick()
        compose.onNodeWithText("בתאריך…").assertIsNotSelected()
        compose.onNodeWithText("אישור").performClick()
        assertEquals(setOf("time", "days"), picked?.args?.keys)
    }

    @Test
    fun everySavedPlaceMayBeArrivedAtAndLeft() {
        tools = loaded
        open(current = null)
        compose.onNodeWithText("מגיעים").performScrollTo().performClick()
        compose.onNodeWithText("הביתה").assertIsDisplayed()
        // One that nobody knows where it is may be chosen: the page then says so, and offers to save it.
        compose.onNodeWithText("לסבתא").performClick()
        assertEquals(place("trigger.place.arrive", "1"), picked)
        compose.onNodeWithContentDescription("חזרה").performClick()
        compose.onNodeWithText("יוצאים").performScrollTo().performClick()
        compose.onNodeWithText("מהעבודה").performClick()
        assertEquals(place("trigger.place.leave", SavedPlace.WORK), picked)
    }

    @Test
    fun aPlaceIsAddedOnTheWay() {
        tools = loaded
        open(current = null)
        compose.onNodeWithText("מגיעים").performScrollTo().performClick()
        compose.onNodeWithText("מקום חדש").assertIsDisplayed()
        // The name's field keeps a cursor ticking.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("מקום חדש").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithContentDescription("שם המקום").performTextReplacement("הסטודיו")
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText("שמירה").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(place("trigger.place.arrive", "new"), picked)
    }

    /** "לא בין 23:00 ל-07:00": changing the hours does not turn the condition over. */
    @Test
    fun aConditionThatMustNotHoldStaysSoWhenItsValuesChange() {
        val hours = PlanCall(
            "condition.time.between",
            mapOf("from" to JsonPrimitive("23:00"), "to" to JsonPrimitive("07:00")),
        )
        val not = ConditionNode.Not(ConditionNode.Call(hours))
        val changed = mutableListOf<ConditionNode>()
        compose.setThemed {
            AutomationScreen(
                AutomationPage(
                    loading = false,
                    trigger = WhenRow(PlanCall("trigger.headphones"), Piece(OzerIcons.Headphones, "כשמחברים אוזניות")),
                    conditions = listOf(IfRow(not, Piece(OzerIcons.Schedule, "לא בין 23:00 ל-07:00"))),
                    tools = listOf(
                        AutomationTool(
                            hours.call,
                            AutomationTool.Kind.CONDITION,
                            name = hours.call,
                            icon = null,
                            tags = emptyList(),
                            params = emptyList(),
                        ),
                    ),
                ),
                name = "",
                actions = AutomationActions(
                    onCondition = { _, node -> changed += node },
                    preview = { CallPreview(ok = true, data = mapOf("text" to "בין 23:00 ל-07:00")) },
                ),
            )
        }
        compose.onNodeWithText("לא בין 23:00 ל-07:00").performScrollTo().performClick()
        compose.onNodeWithText("שינוי").performClick()
        compose.onNodeWithText("אישור").performClick()
        assertEquals(listOf<ConditionNode>(not), changed)
    }

    /** Turning the phone while a trigger is being chosen left the page without the panel. */
    @Test
    fun turningThePhoneLeavesTheTileOpen() {
        val tester = StateRestorationTester(compose)
        tester.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) {
                AutomationScreen(
                    AutomationPage(loading = false, tools = loaded),
                    name = "",
                    actions = AutomationActions(onTrigger = { picked = it }),
                )
            }
        }
        compose.onNodeWithText("זמן, מקום או חיבור").performClick()
        compose.onNodeWithText("אוזניות").performScrollTo().performClick()
        compose.onNodeWithText("מחברים").assertIsDisplayed()
        tester.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("מחברים").assertIsDisplayed().performClick()
        assertEquals("trigger.headphones", picked?.call)
    }

    private fun turnable(panel: @Composable () -> Unit) = StateRestorationTester(compose).also { tester ->
        tester.setContent {
            OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) { panel() }
        }
    }

    /** The form was open after the turn, with what the trigger was before it was touched. */
    @Test
    fun turningThePhoneKeepsWhatWasChosenInTheForm() {
        val tester = turnable {
            WhenPanel(
                tools = loaded,
                current = beforeCandles,
                preview = { CallPreview(ok = true) },
                onPick = { picked = it },
                onDismiss = {},
            )
        }
        compose.onNodeWithText("חצי שעה לפני").performClick()
        compose.waitForIdle()
        tester.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("חצי שעה לפני").assertIsSelected()
        compose.onNodeWithText("שעה לפני").assertIsNotSelected()
        compose.onNodeWithText("אישור").performClick()
        assertEquals(beforeCandles.args + ("before" to JsonPrimitive(1_800)), picked?.args)
    }

    @Test
    fun turningThePhoneKeepsWhatWasWrittenInTheForm() {
        var step: PlanStep? = null
        val tester = turnable { DoPanel(onPick = { step = it }, onWords = { false }, onDismiss = {}) }
        compose.onNodeWithText("פתק").performScrollTo().performClick()
        compose.onNodeWithContentDescription("מה לרשום?").performTextReplacement("לקנות חלב")
        compose.waitForIdle()
        tester.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("אישור").performClick()
        assertEquals("notes.create" to JsonPrimitive("לקנות חלב"), step?.let { it.call to it.args["text"] })
    }

    /** The fields of a form are in the panel's own window, which only an activity that is made again keeps. */
    private fun turning(panel: @Composable () -> Unit): () -> Unit {
        val screen = (compose as AndroidComposeTestRule<*, *>).activityRule as ActivityScenarioRule<*>
        val show = {
            screen.scenario.onActivity { activity ->
                (activity as ComponentActivity).setContent {
                    OzerTheme(preset = StylePresets.Expressive, darkTheme = false, dynamicColor = false) { panel() }
                }
            }
            compose.waitForIdle()
        }
        show()
        return {
            screen.scenario.recreate()
            show()
        }
    }

    /** A form that lacked something has no step yet, and started again from nothing. */
    @Test
    fun turningThePhoneKeepsAFormThatIsNotWholeYet() {
        var step: PlanStep? = null
        val turn = turning { DoPanel(onPick = { step = it }, onWords = { false }, onDismiss = {}) }
        compose.onNodeWithText("הודעה").performScrollTo().performClick()
        compose.onNodeWithText("וואטסאפ").performClick()
        compose.onNodeWithContentDescription("למי?").performTextReplacement("אמא")
        compose.waitForIdle()
        turn()
        compose.onNodeWithText("וואטסאפ").assertIsSelected()
        compose.onNodeWithContentDescription("מה לכתוב?").performTextReplacement("הגעתי")
        compose.onNodeWithText("אישור").performClick()
        assertEquals(
            Triple("whatsapp.send", JsonPrimitive("אמא"), JsonPrimitive("הגעתי")),
            step?.let { Triple(it.call, it.args["contact"], it.args["text"]) },
        )
    }

    @Test
    fun turningThePhoneKeepsAnIntentThatIsNotWholeYet() {
        val turn = turning { DoPanel(onPick = {}, onWords = { false }, onDismiss = {}) }
        compose.onNodeWithText("אינטנט").performScrollTo().performClick()
        compose.onNodeWithContentDescription("שם (לא חובה)").performTextReplacement("לפתוח מפה")
        compose.waitForIdle()
        turn()
        compose.onNodeWithText("לפתוח מפה").assertExists()
    }
}
