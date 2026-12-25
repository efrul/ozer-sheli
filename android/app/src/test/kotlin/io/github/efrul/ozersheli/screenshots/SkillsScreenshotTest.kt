package io.github.efrul.ozersheli.screenshots

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.efrul.ozersheli.ui.settings.SettingsTopic
import io.github.efrul.ozersheli.ui.skills.SentenceEffect
import io.github.efrul.ozersheli.ui.skills.Skill
import io.github.efrul.ozersheli.ui.skills.SkillDetailActions
import io.github.efrul.ozersheli.ui.skills.SkillDetailScreen
import io.github.efrul.ozersheli.ui.skills.SkillDetailUiState
import io.github.efrul.ozersheli.ui.skills.SkillOrigin
import io.github.efrul.ozersheli.ui.skills.SkillSentence
import io.github.efrul.ozersheli.ui.skills.SkillTopic
import io.github.efrul.ozersheli.ui.skills.SkillsActions
import io.github.efrul.ozersheli.ui.skills.SkillsCatalog
import io.github.efrul.ozersheli.ui.skills.SkillsScreen
import io.github.efrul.ozersheli.ui.skills.SkillsUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * "מה אפשר לבקש" (docs/design/screens.md §8): the list, one topic of it, a skill's page, and the confirmation of a
 * sentence that changes something.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [Shots.SDK], qualifiers = Shots.PHONE, application = Application::class)
class SkillsScreenshotTest {
    @get:Rule(order = 0)
    val device = ShotDevice()

    @get:Rule(order = 1)
    val compose = createComposeRule()

    private fun answer(text: String, tool: String, name: String, answer: String? = null) =
        SkillSentence(text, tool, name, SentenceEffect.ANSWER, answer)

    private fun change(text: String, tool: String, name: String) =
        SkillSentence(text, tool, name, SentenceEffect.CHANGE)

    private val hebcal = Skill(
        id = "core.hebcal",
        name = "לוח עברי וזמנים",
        summary = "התאריך העברי, זמני היום, פרשת השבוע, הדף היומי וכמה ימים עד חג",
        icon = "calendar_month",
        topic = "time",
        origin = SkillOrigin.BUILTIN,
        version = "0.5.1",
        permissions = emptyList(),
        tools = listOf("השעה", "התאריך", "התאריך העברי", "פרשת השבוע", "זמני היום", "הדף היומי", "כמה ימים עד"),
        sentences = listOf(
            answer("מתי השקיעה", "zmanim.time", "זמני היום", "שקיעה היום ב-16:37"),
            answer("מה התאריך העברי היום", "hebcal.today", "התאריך העברי", "היום ו׳ בטבת תשפ״ז"),
            answer("מה הפרשה השבוע", "hebcal.parasha", "פרשת השבוע", "פרשת השבוע: ויגש"),
            answer("כמה ימים עד ט״ו בשבט", "hebcal.until", "כמה ימים עד"),
        ),
    )

    private val reminders = Skill(
        id = "core.reminders",
        name = "תזכורות",
        summary = "להזכיר דבר בזמן מסוים, או כל שבוע או חודש",
        icon = "notifications",
        topic = "productivity",
        origin = SkillOrigin.BUILTIN,
        version = "0.2.3",
        permissions = listOf("android.permission.POST_NOTIFICATIONS", "android.permission.SCHEDULE_EXACT_ALARM"),
        tools = listOf("תזכורת חדשה", "תזכורת קבועה", "התזכורות שלי"),
        sentences = listOf(
            change("תזכירו לי מחר בשמונה לקנות חלב", "reminders.create", "תזכורת חדשה"),
            change("תזכירו לי כל יום ראשון בשמונה לשים את הפח", "reminders.repeat", "תזכורת קבועה"),
            answer("מה התזכורות שלי", "reminders.list", "התזכורות שלי"),
        ),
    )

    private val calc = Skill(
        id = "core.calc",
        name = "חישובים",
        summary = "לחשב בדיבור: חשבון, אחוזים, המרת יחידות וגימטריה",
        icon = "calculate",
        topic = "info",
        origin = SkillOrigin.BUILTIN,
        version = "0.3.1",
        permissions = emptyList(),
        tools = listOf("חשבון", "אחוזים", "גימטריה"),
        sentences = listOf(answer("כמה זה 15 אחוז מ-240", "calc.percent", "אחוזים", "15% מ-240 זה 36")),
    )

    private val music = Skill(
        id = "core.music",
        name = "מוזיקה בטלפון",
        summary = "לנגן שיר, אמן, אלבום או פלייליסט לפי השם",
        icon = "play_circle",
        topic = "media",
        origin = SkillOrigin.BUILTIN,
        version = "0.2.1",
        permissions = emptyList(),
        tools = listOf("ניגון לפי שם", "מה מתנגן"),
        sentences = listOf(
            change("תנגנו את השיר הראשון באלבום", "music.play", "ניגון לפי שם"),
            answer("מה מתנגן עכשיו", "music.now", "מה מתנגן"),
        ),
    )

    private val pedometer = Skill(
        id = "app.agui.pedometer",
        name = "מונה הצעדים של הטלפון",
        summary = "כמה צעדים נספרו היום, אתמול או ביום אחר",
        icon = "info",
        topic = "device",
        origin = SkillOrigin.IMPORTED,
        version = "0.1.0",
        permissions = emptyList(),
        tools = listOf("כמה צעדים"),
        sentences = listOf(answer("כמה צעדים הלכתי היום", "pedometer.steps", "כמה צעדים")),
    )

    private val catalog = SkillsCatalog(
        skills = listOf(hebcal, reminders, calc, music, pedometer),
        topics = listOf(
            SkillTopic("time", "זמן", "schedule", listOf("core.hebcal")),
            SkillTopic("productivity", "ארגון", "task_alt", listOf("core.reminders")),
            SkillTopic("device", "מכשיר", "smartphone", listOf("app.agui.pedometer")),
            SkillTopic("media", "מדיה", "play_circle", listOf("core.music")),
            SkillTopic("info", "מידע", "lightbulb", listOf("core.calc")),
        ),
    )

    @Test
    fun store() = compose.capture("skills") { SkillsScreen(SkillsUiState(catalog), SkillsActions()) }

    /** The chip of a topic leaves its rows only. */
    @Test
    fun storeTopics() {
        compose.setThemed { SkillsScreen(SkillsUiState(catalog), SkillsActions()) }
        compose.onNodeWithText("לוח עברי וזמנים").assertExists()
        compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText("מידע"))
        compose.onNode(hasText("מידע") and hasClickAction()).performClick()
        compose.onNodeWithText("חישובים").assertExists()
        compose.onNodeWithText("לוח עברי וזמנים").assertDoesNotExist()
        compose.captureRoot("skills_topics")
    }

    /** A swipe goes from all of them to the first topic, and on; the pill of the topic that is shown is in sight. */
    @Test
    fun aSwipeGoesBetweenTopics() {
        compose.setThemed { SkillsScreen(SkillsUiState(catalog), SkillsActions()) }
        compose.onRoot().performTouchInput { swipeRight() }
        assertShown("לוח עברי וזמנים", 1)
        assertShown("תזכורות", 0)
        repeat(4) { compose.onRoot().performTouchInput { swipeRight() } }
        assertShown("חישובים", 1)
        compose.onNode(hasText("מידע") and hasClickAction()).assertIsDisplayed().assertIsSelected()
        compose.onRoot().performTouchInput { swipeLeft() }
        assertShown("מוזיקה בטלפון", 1)
    }

    private fun assertShown(text: String, count: Int) {
        compose.onAllNodesWithText(text).filter(isInWindow).assertCountEquals(count)
    }

    @Test
    fun detail() = compose.capture("skill_detail") {
        SkillDetailScreen(SkillDetailUiState(hebcal), SkillDetailActions())
    }

    /** A sentence that changes something asks first, and runs only once confirmed. */
    @Test
    fun confirmation() {
        val tried = mutableListOf<String>()
        compose.setThemed {
            SkillDetailScreen(SkillDetailUiState(reminders), SkillDetailActions(onTry = { tried += it.text }))
        }
        compose.onNodeWithText("„תזכירו לי מחר בשמונה לקנות חלב”").performClick()
        compose.captureScreen("skill_try_confirm")
        assertEquals(emptyList<String>(), tried)
        compose.onNodeWithText("לנסות").performClick()
        assertEquals(listOf("תזכירו לי מחר בשמונה לקנות חלב"), tried)
    }

    /** "התאמה": a skill with settings of its own opens their topic; one without has no button. */
    @Test
    fun tune() {
        val tuned = mutableListOf<SettingsTopic>()
        compose.setThemed {
            SkillDetailScreen(SkillDetailUiState(music), SkillDetailActions(onTune = { tuned += it }))
        }
        compose.captureRoot("skill_detail_tune")
        compose.onNodeWithText("התאמה: ברירות מחדל").performClick()
        assertEquals(listOf(SettingsTopic.DEFAULTS), tuned)
    }

    @Test
    fun noTune() {
        compose.setThemed { SkillDetailScreen(SkillDetailUiState(calc), SkillDetailActions()) }
        compose.onNodeWithText("התאמה", substring = true).assertDoesNotExist()
    }

    /** A sentence that only reads runs at once. */
    @Test
    fun answerRunsAtOnce() {
        val tried = mutableListOf<String>()
        compose.setThemed {
            SkillDetailScreen(SkillDetailUiState(hebcal), SkillDetailActions(onTry = { tried += it.text }))
        }
        compose.onNodeWithText("„מתי השקיעה”").performClick()
        assertEquals(listOf("מתי השקיעה"), tried)
    }

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneStore() = store()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneStoreTopics() = storeTopics()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneDetail() = detail()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneConfirmation() = confirmation()

    @Test
    @Config(qualifiers = Shots.MINI_PHONE)
    fun miniPhoneTune() = tune()
}
